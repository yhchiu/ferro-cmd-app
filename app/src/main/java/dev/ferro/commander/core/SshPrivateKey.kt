package dev.ferro.commander.core

import com.hierynomus.sshj.userauth.keyprovider.OpenSSHKeyV1KeyFile
import dev.ferro.commander.MAX_KEY_BYTES
import net.schmizz.sshj.common.Ed25519KeyFactory
import net.schmizz.sshj.userauth.keyprovider.KeyPairWrapper
import net.schmizz.sshj.userauth.password.PasswordUtils
import org.bouncycastle.asn1.pkcs.PrivateKeyInfo
import org.bouncycastle.asn1.pkcs.RSAPrivateKey
import org.bouncycastle.asn1.sec.ECPrivateKey
import org.bouncycastle.asn1.x509.SubjectPublicKeyInfo
import org.bouncycastle.crypto.params.Ed25519PrivateKeyParameters
import org.bouncycastle.crypto.params.ECPrivateKeyParameters
import org.bouncycastle.crypto.util.PrivateKeyFactory
import org.bouncycastle.jcajce.provider.asymmetric.edec.KeyFactorySpi
import org.bouncycastle.jcajce.provider.asymmetric.edec.SignatureSpi
import org.bouncycastle.jce.provider.BouncyCastleProvider
import org.bouncycastle.openssl.*
import org.bouncycastle.openssl.bc.BcPEMDecryptorProvider
import org.bouncycastle.openssl.jcajce.JcaPEMKeyConverter
import org.bouncycastle.openssl.jcajce.JceOpenSSLPKCS8DecryptorProviderBuilder
import org.bouncycastle.pkcs.PKCS8EncryptedPrivateKeyInfo
import java.security.KeyFactory
import java.security.Provider
import java.security.Security
import java.security.Signature

internal object SshPrivateKey {
    // SSHJ uses JCA directly. Append only the missing Ed25519 services on older Android.
    fun enableEd25519() {
        if (runCatching { KeyFactory.getInstance("Ed25519"); Signature.getInstance("Ed25519") }.isFailure) {
            Security.addProvider(object : Provider("FerroEd25519", 1.0, "Ed25519 for SSH") {
                init {
                    put("KeyFactory.Ed25519", KeyFactorySpi.Ed25519::class.java.name)
                    put("Signature.Ed25519", SignatureSpi.Ed25519::class.java.name)
                }
            })
        }
    }

    private val pemProvider by lazy { BouncyCastleProvider() }

    fun parse(bytes: ByteArray, passphrase: CharArray): KeyPairWrapper = try {
        require(bytes.size in 1..MAX_KEY_BYTES)
        val header = bytes.inputStream().bufferedReader(Charsets.US_ASCII).use { it.readLine() }
        bytes.inputStream().reader(Charsets.US_ASCII).use { reader ->
            if (header == "-----BEGIN OPENSSH PRIVATE KEY-----") {
                val password = passphrase.copyOf()
                try {
                    val file = OpenSSHKeyV1KeyFile()
                    file.init(reader, null, PasswordUtils.createOneOff(password))
                    KeyPairWrapper(file.public, file.private)
                } finally {
                    password.fill('\u0000')
                }
            } else {
                val info = when (val item = PEMParser(reader).use { it.readObject() }) {
                    is PEMEncryptedKeyPair -> decryptLegacy(item, passphrase)
                    is PEMKeyPair -> item.privateKeyInfo
                    is PrivateKeyInfo -> item
                    is PKCS8EncryptedPrivateKeyInfo -> item.decryptPrivateKeyInfo(
                        JceOpenSSLPKCS8DecryptorProviderBuilder().setProvider(pemProvider).build(passphrase))
                    else -> error("Unsupported private key")
                }
                fromPem(info)
            }
        }
    } catch (_: Exception) {
        throw StorageError("無法讀取 SFTP 私鑰，請檢查格式及 Passphrase")
    }

    // Traditional OpenSSL PEM uses password bytes. The lightweight BC API consumes
    // the low byte of each character, so pass each UTF-8 byte separately.
    private fun decryptLegacy(item: PEMEncryptedKeyPair, passphrase: CharArray): PrivateKeyInfo {
        val bytes = PasswordUtils.toByteArray(passphrase)
        val password = CharArray(bytes.size) { (bytes[it].toInt() and 255).toChar() }
        try {
            return item.decryptKeyPair(BcPEMDecryptorProvider(password)).privateKeyInfo
        } finally {
            bytes.fill(0)
            password.fill('\u0000')
        }
    }

    private fun fromPem(info: PrivateKeyInfo): KeyPairWrapper {
        val algorithm = info.privateKeyAlgorithm
        val public = when (algorithm.algorithm.id) {
            "1.2.840.113549.1.1.1" -> {
                val rsa = RSAPrivateKey.getInstance(info.parsePrivateKey())
                SubjectPublicKeyInfo(algorithm, org.bouncycastle.asn1.pkcs.RSAPublicKey(rsa.modulus, rsa.publicExponent))
            }
            "1.2.840.10045.2.1" -> {
                val point = ECPrivateKey.getInstance(info.parsePrivateKey()).publicKey?.bytes ?: run {
                    val ec = PrivateKeyFactory.createKey(info) as ECPrivateKeyParameters
                    ec.parameters.g.multiply(ec.d).getEncoded(false)
                }
                SubjectPublicKeyInfo(algorithm, point)
            }
            "1.3.101.112" -> {
                val ed = PrivateKeyFactory.createKey(info) as Ed25519PrivateKeyParameters
                val seed = ed.encoded
                try {
                    return KeyPairWrapper(Ed25519KeyFactory.getPublicKey(ed.generatePublicKey().encoded),
                        Ed25519KeyFactory.getPrivateKey(seed))
                } finally {
                    seed.fill(0)
                }
            }
            else -> error("Unsupported key algorithm")
        }
        return KeyPairWrapper(JcaPEMKeyConverter().getKeyPair(PEMKeyPair(public, info)))
    }
}

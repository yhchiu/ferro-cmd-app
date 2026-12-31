# Android uses SMBJ's NTLM authenticator, never the desktop Kerberos provider.
-dontwarn org.ietf.jgss.**
-dontwarn javax.security.auth.kerberos.**
# MBassador's optional expression-language filters are unused by SMBJ.
-dontwarn javax.el.**
-keepattributes RuntimeVisibleAnnotations
-keepclassmembers class * {
    @net.engio.mbassy.listener.Handler <methods>;
}
# SubscriptionFactory looks this up by the constructor's parameter type.
-keep,allowobfuscation class net.engio.mbassy.dispatch.ReflectiveHandlerInvocation {
    public <init>(net.engio.mbassy.subscription.SubscriptionContext);
}
# JCA instantiates these Ed25519 services and the PEM decryptor's algorithms by name.
-keep,allowobfuscation class org.bouncycastle.jcajce.provider.asymmetric.edec.KeyFactorySpi$Ed25519 { public <init>(); }
-keep,allowobfuscation class org.bouncycastle.jcajce.provider.asymmetric.edec.SignatureSpi$Ed25519 { public <init>(); }
-keep class org.bouncycastle.jcajce.provider.symmetric.AES$* { public <init>(); }
-keep class org.bouncycastle.jcajce.provider.symmetric.PBEPBKDF2$* { public <init>(); }
-keep class org.bouncycastle.jcajce.provider.digest.SHA*$* { public <init>(); }

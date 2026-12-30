# Android uses SMBJ's NTLM authenticator, never the desktop Kerberos provider.
-dontwarn org.ietf.jgss.**
-dontwarn javax.security.auth.kerberos.**
# MBassador's optional expression-language filters are unused by SMBJ.
-dontwarn javax.el.**
-keepattributes RuntimeVisibleAnnotations
-keepclassmembers class * {
    @net.engio.mbassy.listener.Handler <methods>;
}

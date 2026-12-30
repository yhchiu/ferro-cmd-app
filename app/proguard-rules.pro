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

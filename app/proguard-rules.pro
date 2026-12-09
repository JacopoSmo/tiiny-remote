# R8 for Tiiny Remote (release builds).

# Names stay readable: the app's log, 🔬 Analyse and the Bug reporter show class names and stack traces.
-dontobfuscate
-keepattributes SourceFile,LineNumberTable,*Annotation*,Signature,InnerClasses,EnclosingMethod

# Libraries that find their own classes by name (providers, ciphers, protocols): kept whole.
# Email (IMAP/SMTP): JavaMail loads its providers from META-INF files.
-keep class com.sun.mail.** { *; }
-keep class javax.mail.** { *; }
-keep class javax.activation.** { *; }
-keep class com.sun.activation.** { *; }
-keep class myjava.awt.datatransfer.** { *; }
# SSH (NAS agent, temperatures): JSch picks key exchanges and ciphers by class name.
-keep class com.jcraft.jsch.** { *; }
# Cryptography providers.
-keep class org.bouncycastle.** { *; }
-keep class org.conscrypt.** { *; }
# PDF reading (fonts and resources by name).
-keep class com.tom_roush.** { *; }

# Optional parts of those libraries that Android doesn't have and the app doesn't use.
-dontwarn java.awt.**
-dontwarn javax.naming.**
-dontwarn javax.security.auth.callback.**
-dontwarn org.ietf.jgss.**
-dontwarn com.sun.jna.**
-dontwarn org.newsclub.**
-dontwarn org.slf4j.**
-dontwarn org.apache.logging.log4j.**
-dontwarn org.apache.log4j.**
-dontwarn com.gemalto.jp2.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
-dontwarn javax.annotation.**
-dontwarn com.google.errorprone.annotations.**
-dontwarn org.jetbrains.annotations.**

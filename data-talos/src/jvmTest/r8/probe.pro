# Rules of MinifiedGatewayTest's R8 run on top of app-android/proguard-rules.pro: the entry point, and what the JVM
# classpath lacks. Nothing here may keep Bouncy Castle: that is what the test is about.
-keep class io.github.johnnycube.poctos.data.talos.MinifiedProbe {
    public static void main(java.lang.String[]);
}

# OkHttp's JVM artifact can run on Conscrypt and OpenJSSE, which nobody ships here; its Android artifact has no such code.
-dontwarn org.conscrypt.**
-dontwarn org.openjsse.**

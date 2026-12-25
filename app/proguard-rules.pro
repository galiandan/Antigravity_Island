# Official libxposed API 102 ProGuard/R8 rules
-dontwarn io.github.libxposed.annotation.**
-adaptresourcefilecontents META-INF/xposed/java_init.list
-keep,allowoptimization,allowobfuscation public class * extends io.github.libxposed.api.XposedModule { public <init>(); }

# Preserve reflection-instantiated Android components and org.json usage
-dontwarn java.lang.invoke.**

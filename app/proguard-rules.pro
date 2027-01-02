# R8 混淆规则（v1.2 起 release 开 minifyEnabled）
# 关闭混淆后没用的行全部删掉，只留真正需要的。

# sherpa-onnx 的 JNI 层按字段名反射读写 Java 配置对象（OfflineTtsConfig、GenerationConfig、
# OfflineTtsModelConfig 等），类名与字段名被改名会直接崩在 native 里，整包保留原名
-keep class com.k2fsa.sherpa.onnx.** { *; }

# 保留 native 方法名，JNI 用 RegisterNatives / 名字查找都依赖它
-keepclasseswithmembernames class * {
    native <methods>;
}

# 自定义 View 由布局 XML 反射实例化，构造函数不能丢
-keep public class * extends android.view.View {
    public <init>(android.content.Context);
    public <init>(android.content.Context, android.util.AttributeSet);
    public <init>(android.content.Context, android.util.AttributeSet, int);
}

# Activity 由系统按 Manifest 类名实例化
-keep public class * extends android.app.Activity

# junrar（CBR 解压）：保守起见整包保留，避免 R8 裁掉按枚举名/异常类型判断的类
-keep class com.github.junrar.** { *; }

# SLF4J 的 LoggerFactory 按类名加载 StaticLoggerBinder；没有实现时应静默退回 NOP
-dontwarn org.slf4j.**
-keep class org.slf4j.** { *; }

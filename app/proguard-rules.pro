# 只移除日志调用，保留全部类名（反射/ViewBinding 都不需要保留规则，这里保守一点）
-assumenosideeffects class android.util.Log {
    public static int v(...);
    public static int d(...);
}

# Kotlin 元数据留着，异常栈能看懂
-keepattributes *Annotation*, InnerClasses, Signature, Exceptions

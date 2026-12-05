# JNI: R8 не должен переименовывать класс с native-методами и интерфейс-приёмник,
# иначе имена символов не совпадут с собранной библиотекой.
-keep class io.keaboard.ai.llm.local.LlamaBridge { *; }
-keep interface io.keaboard.ai.llm.local.TokenSink { *; }
-keepclasseswithmembernames class * {
    native <methods>;
}

-keepattributes SourceFile,LineNumberTable

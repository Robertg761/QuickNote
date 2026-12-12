# Keep Kotlin metadata and annotations used by Jackson / Anthropic SDK
-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod,RuntimeVisibleAnnotations,RuntimeVisibleParameterAnnotations
-keep class kotlin.Metadata { *; }

# Keep only the Anthropic messages models & Jackson annotations/deserializers needed at runtime
-keep class com.anthropic.models.messages.** { *; }
-keep class com.anthropic.core.** { *; }
-keep class com.fasterxml.jackson.annotation.** { *; }
-keepclassmembers class * {
    @com.fasterxml.jackson.annotation.* <fields>;
    @com.fasterxml.jackson.annotation.* <methods>;
}
-dontwarn com.anthropic.**
-dontwarn com.fasterxml.jackson.**

# Optional JVM / platform classes referenced by transitive deps
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn org.conscrypt.**
-dontwarn org.openjsse.**
-dontwarn org.bouncycastle.**
-dontwarn javax.annotation.**
-dontwarn java.lang.invoke.StringConcatFactory
-dontwarn com.google.auto.value.**
-dontwarn java.lang.reflect.AnnotatedType
-dontwarn java.lang.reflect.AnnotatedParameterizedType
-dontwarn io.opentelemetry.**
-dontwarn com.github.victools.jsonschema.**

# Android components registered in the manifest
-keep public class com.quicknote.app.MainActivity { *; }
-keep public class com.quicknote.app.QuickWidget { *; }
-keep public class com.quicknote.app.VoiceTileService { *; }
-keep public class com.quicknote.app.ReminderReceiver { *; }
-keep public class com.quicknote.app.ReminderBootReceiver { *; }
-keep public class com.quicknote.app.PendingSyncWorker { *; }
-keep public class com.quicknote.app.update.UpdateFileProvider { *; }

# Modelos da API são (de)serializados com kotlinx.serialization.
-keepclassmembers @kotlinx.serialization.Serializable class dev.musika.app.** {
    *** Companion;
    kotlinx.serialization.KSerializer serializer(...);
}
# Interfaces Retrofit
-keep,allowobfuscation interface dev.musika.app.data.api.MusikaApi
-keepattributes Signature, InnerClasses, EnclosingMethod, *Annotation*

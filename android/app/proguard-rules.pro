# Regras do R8. O build de release está com isMinifyEnabled = false (veja build.gradle.kts);
# estas regras valem se o R8 for religado.

# Retrofit lê, por reflexão, a assinatura genérica de cada método da interface,
# inclusive o tipo de retorno escondido no Continuation<T> dos métodos suspend.
# Sem isso o R8 apaga as assinaturas e o Retrofit vê só java.lang.Object
# ("Unable to create converter for class java.lang.Object").
-keepattributes Signature, InnerClasses, EnclosingMethod, Exceptions
-keepattributes RuntimeVisibleAnnotations, RuntimeVisibleParameterAnnotations, AnnotationDefault
-keep interface dev.musika.app.data.api.MusikaApi { *; }
-keep,allowobfuscation,allowshrinking class kotlin.coroutines.Continuation
-keep,allowobfuscation,allowshrinking interface retrofit2.Call
-keep,allowobfuscation,allowshrinking class retrofit2.Response

# Modelos da API e rotas de navegação usam kotlinx.serialization. O conversor do
# Retrofit procura o serializer pelo tipo em tempo de execução, então as classes
# @Serializable do app ficam inteiras (são poucas e pequenas).
-keep @kotlinx.serialization.Serializable class dev.musika.app.** { *; }
-keepclassmembers @kotlinx.serialization.Serializable class dev.musika.app.** {
    *** Companion;
    kotlinx.serialization.KSerializer serializer(...);
}
-keep class dev.musika.app.data.api.** { *; }

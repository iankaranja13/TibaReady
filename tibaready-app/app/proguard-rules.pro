# Classes that Gson reads and writes by reflection. Field names map to the API's JSON keys, so
# they must survive shrinking and renaming.
-keep class com.tibaready.app.data.model.** { *; }
-keep class com.tibaready.app.data.session.Session { *; }
-keep class com.tibaready.app.data.remote.ApiModels { *; }
-keep class com.tibaready.app.data.remote.ApiModels$* { *; }

# The Retrofit service interface is instantiated through a dynamic proxy.
-keep,allowobfuscation interface com.tibaready.app.data.remote.TibaApi

# Generic signatures are needed to resolve Call<Page<T>> return types at runtime.
-keepattributes Signature, InnerClasses, EnclosingMethod, *Annotation*

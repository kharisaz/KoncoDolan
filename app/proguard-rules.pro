# Keep rules R8 untuk KoncoDalan (Release Build)
-keepattributes SourceFile,LineNumberTable,*Annotation*,Signature,InnerClasses,EnclosingMethod

# Model POJO Firebase Realtime Database & Gson
-keep class com.koncodalan.model.** { *; }

# Entitas Room Database
-keep class com.koncodalan.data.local.TripHistoryEntity { *; }

# Retrofit service interface
-keep interface com.koncodalan.data.remote.AiApiService { *; }

# OSMDroid tile providers & overlays
-dontwarn org.osmdroid.**
-keep class org.osmdroid.** { *; }

# Retrofit / OkHttp / Gson optional annotations
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn retrofit2.**
-dontwarn org.codehaus.mojo.animal_sniffer.IgnoreJRERequirement

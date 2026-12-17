# R8 rules for the k24 user app release build.
# Firebase, Play Services Auth and Play Integrity ship their own consumer rules.

# Keep annotations, generics and inner class metadata.
-keepattributes Signature,InnerClasses,EnclosingMethod,*Annotation*

# Keep the app's own classes, data models and API client intact. This guards
# against reflection, Kotlin metadata and JSON field access changes by R8.
-keep class com.k24.rewards.** { *; }

# Keep Firebase / Google Play Services auth and integrity classes that are
# loaded by reflection at runtime.
-keep class com.google.firebase.** { *; }
-keep class com.google.android.gms.** { *; }
-keep class com.google.android.play.core.integrity.** { *; }

# Keep line numbers out of release stack traces.
-renamesourcefileattribute SourceFile

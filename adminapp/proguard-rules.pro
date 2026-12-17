# R8 rules for the k24 admin app release build.
# Firebase and Play Services Auth ship their own consumer rules.

# Keep annotations, generics and inner class metadata.
-keepattributes Signature,InnerClasses,EnclosingMethod,*Annotation*

# Keep the app's own classes, data models and API client intact.
-keep class com.k24.rewards.admin.** { *; }

# Keep Firebase / Google Play Services auth classes loaded by reflection.
-keep class com.google.firebase.** { *; }
-keep class com.google.android.gms.** { *; }

# Keep line numbers out of release stack traces.
-renamesourcefileattribute SourceFile

# Proguard rules for Petrol Map UK

# Data Models
-keep class com.zeetech.petrolmap.fuelpricesuk.data.model.** { *; }

# Osmdroid
-keep class org.osmdroid.** { *; }
-dontwarn org.osmdroid.**

# OkHttp & Okio
-dontwarn okhttp3.**
-dontwarn okio.**

# Play Core (In-App Review & In-App Updates) & Play Services
-keep class com.google.android.play.core.** { *; }
-dontwarn com.google.android.play.core.**
-dontwarn com.google.android.gms.**
-dontwarn com.google.android.gms.internal.location.**
-dontwarn com.google.android.gms.common.annotation.NoNullnessRewrite

# Kotlin Standard Library & Coroutines
-dontwarn kotlin.**
-dontwarn kotlinx.**
-keepattributes *Annotation*, InnerClasses, EnclosingMethod, Signature

# Firebase Crashlytics
-keepattributes SourceFile, LineNumberTable
-keep public class * extends java.lang.Exception
-keep class com.google.firebase.crashlytics.** { *; }
-dontwarn com.google.firebase.crashlytics.**

# Google Mobile Ads Mediation & Meta Audience Network
-keep class com.google.ads.mediation.facebook.** { *; }
-keep class com.facebook.ads.** { *; }
-dontwarn com.facebook.ads.**
-keep class com.google.android.gms.ads.** { *; }
-keep class com.google.android.ump.** { *; }

# Google Play Billing
-keep class com.android.billingclient.** { *; }

# AndroidX WorkManager, Room & Startup (used by Play Services Ads / Firebase)
-keep class androidx.work.** { *; }
-keep class * extends androidx.work.ListenableWorker {
    public <init>(android.content.Context, androidx.work.WorkerParameters);
}
-keep class * extends androidx.room.RoomDatabase { *; }
-keep class androidx.work.impl.WorkDatabase_Impl { *; }
-keep class androidx.startup.** { *; }

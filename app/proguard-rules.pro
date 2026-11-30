# Keep Navigation 3 saved-state routes and serializers for upgrade compatibility.
-keep class com.tldr.workspace.ui.** { *; }
-keepclassmembers class com.tldr.workspace.ui.** {
    *** Companion;
    kotlinx.serialization.KSerializer serializer(...);
}

# Keep saved-state enums persisted in Android bundles.
-keepclassmembers enum com.tldr.workspace.data.** {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}
-keep class com.tldr.workspace.data.WorkStatus { *; }
-keep class com.tldr.workspace.data.IssuePriority { *; }

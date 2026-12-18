# Kuma release shrinking rules (R8).

# The default SavedState ViewModel factory creates LibraryViewModel by reflection.
-keep class com.ishar.kuma.LibraryViewModel {
    <init>(android.app.Application, androidx.lifecycle.SavedStateHandle);
}

# Enum constant names are stored in SharedPreferences (sort criterion, subtitle modes, ...)
# and read back with valueOf(), so they must keep their real names.
-keep enum com.ishar.kuma.** { *; }

# Stack traces stay readable in crash reports.
-keepattributes SourceFile, LineNumberTable
-renamesourcefileattribute SourceFile

# Annotation-only references that are not needed at runtime.
-dontwarn javax.annotation.**
-dontwarn org.checkerframework.**
-dontwarn org.codehaus.mojo.animal_sniffer.**

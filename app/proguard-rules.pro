# Speed only: shrink and optimize, but keep every name, so stack traces stay readable
# and anything looked up by name keeps working.
-dontobfuscate

# TDLib: the native library creates TdApi objects and calls back into Client through JNI,
# by class and field names. Nothing in this package may be removed or changed.
-keep class org.drinkless.tdlib.** { *; }

# Glance creates the widget's button callbacks from their class names.
-keep class * implements androidx.glance.appwidget.action.ActionCallback { <init>(); }

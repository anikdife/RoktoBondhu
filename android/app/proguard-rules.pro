# Firebase and Play Services ship their own consumer ProGuard rules bundled
# in their AARs, so this file stays mostly empty on purpose. Add project-
# specific keep rules here only if you hit a ClassNotFoundException /
# NoSuchMethodError in a release build that debug builds don't show.

-keepattributes Signature
-keepattributes *Annotation*

# Twilio Programmable Voice
-keep class com.twilio.** { *; }
-keep class tvo.webrtc.** { *; }
-dontwarn tvo.webrtc.**
-keepattributes InnerClasses

# kotlinx.serialization keeps generated serializers via its own consumer rules.
-keepattributes *Annotation*, InnerClasses
-keep,includedescriptorclasses class com.pathtv.app.data.**$$serializer { *; }
-keepclassmembers class com.pathtv.app.data.** { *** Companion; }

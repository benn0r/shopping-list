# kotlinx.serialization keeps its generated serializers through its own consumer rules.
-dontwarn org.slf4j.**

# ML Kit finds its components by reflection (MlKitInitProvider → ComponentDiscovery) and needs
# their no-argument constructors; without them BarcodeScanning.getClient() crashes in release.
-keep class * implements com.google.firebase.components.ComponentRegistrar { <init>(); }
-keep class com.google.mlkit.**.*Registrar { <init>(); }

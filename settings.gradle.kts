pluginManagement {
    repositories { google(); mavenCentral(); gradlePluginPortal() }
}
dependencyResolutionManagement {
    repositories {
        google(); mavenCentral()
        maven("https://maven.ghostscript.com")
    }
}
rootProject.name = "PdfSqueeze"
include(":app")

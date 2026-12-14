plugins {
    `kotlin-dsl`
}

dependencies {
    implementation(plugin(libs.plugins.plugin.publish))
}

java { toolchain {
    // this is fine, even for Java 1.x
    val javaMajor = JavaVersion.current().majorVersion.toInt()
    // Need to limit the Java version for Kotlin to 25.
    // Also prefer the current version to prevent JDK downloads.
    languageVersion.set(JavaLanguageVersion.of(javaMajor.coerceAtMost(25)))
} }

fun DependencyHandler.plugin(plugin: Provider<PluginDependency>) =
    plugin.map { "${it.pluginId}:${it.pluginId}.gradle.plugin:${it.version}" }

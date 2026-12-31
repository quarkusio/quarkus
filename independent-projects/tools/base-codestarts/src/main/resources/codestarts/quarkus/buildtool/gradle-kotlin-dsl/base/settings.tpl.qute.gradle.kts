pluginManagement {
    val quarkusPluginVersion = providers.gradleProperty("quarkusPluginVersion").get()
    val quarkusPluginId = providers.gradleProperty("quarkusPluginId").get()
    repositories {
        mavenCentral()
        gradlePluginPortal()
        mavenLocal()
{#if gradle.plugin-repositories}
{#for rep in gradle.plugin-repositories}
        maven { url = uri("{rep.url}") }
{/for}
{/if}
    }
    plugins {
        id(quarkusPluginId) version quarkusPluginVersion
    }
}
rootProject.name="{project.artifact-id}"

import com.github.benmanes.gradle.versions.updates.DependencyUpdatesTask
import com.vanniktech.maven.publish.JavadocJar
import com.vanniktech.maven.publish.KotlinMultiplatform
import com.vanniktech.maven.publish.MavenPublishBaseExtension
import com.vanniktech.maven.publish.SourcesJar
import com.vanniktech.maven.publish.VersionCatalog

plugins {
    kotlin("multiplatform") apply false
    alias(libs.plugins.kover)
    alias(libs.plugins.dokka) apply false
    alias(libs.plugins.benManes.versions)
    alias(libs.plugins.publish) apply false
}

group = "team.mke"
version = "4.0.0-rc10"

subprojects {
    val isCatalog = name == "catalog"

    apply(plugin = "org.jetbrains.kotlinx.kover")
    apply(plugin = "com.vanniktech.maven.publish")
    apply(plugin = "org.jetbrains.dokka")
    if (isCatalog) {
        apply(plugin = "org.gradle.version-catalog")
    } else {
        apply(plugin = "org.jetbrains.kotlin.multiplatform")
    }

    group = rootProject.group
    version = rootProject.version

    plugins.withId("com.vanniktech.maven.publish") {
        configure<MavenPublishBaseExtension> {
            publishToMavenCentral()
            signAllPublications()
            coordinates(group.toString(), "${rootProject.name}-${name.lowercase()}", version.toString())

            if (isCatalog) {
                configure(VersionCatalog())
            } else {
                configure(KotlinMultiplatform(
                    javadocJar = JavadocJar.Dokka("dokkaGeneratePublicationHtml"),
                    sourcesJar = SourcesJar.Sources(),
                ))
            }

            pom {
                name.set("MKE Utils • ${project.name}")
                description.set("MKE Utils • ${project.name}")
                url.set("https://github.com/mke-development/${rootProject.name}")


                licenses {
                    license {
                        name.set("The Apache License, Version 2.0")
                        url.set("http://www.apache.org/licenses/LICENSE-2.0.txt")
                    }
                }

                scm {
                    connection.set("scm:https://github.com/mke-development/${rootProject.name}.git")
                    developerConnection.set("scm:git@github.com:mke-development/${rootProject.name}.git")
                    url.set("https://github.com/mke-development/${rootProject.name}")
                }

                developers {
                    developer {
                        id.set("RaySmith-ttc")
                        name.set("Ray Smith")
                        email.set("raysmith.ttcreate@gmail.com")
                    }
                }
            }
        }
    }

    plugins.withId("maven-publish") {
        configure<PublishingExtension> {
            repositories {
                maven {
                    name = "GitHubPackages"
                    url = uri("https://maven.pkg.github.com/mke-development/mke-utils")
                    credentials {
                        username = System.getenv("GIT_USERNAME")
                            ?: System.getenv("GITHUB_ACTOR")
                            ?: project.findProperty("gpr.user") as String?
                        password = System.getenv("GIT_TOKEN_PUBLISH")
                            ?: System.getenv("GITHUB_TOKEN")
                            ?: project.findProperty("gpr.key") as String?
                    }
                }
            }
        }
    }
}

tasks {
    named<DependencyUpdatesTask>("dependencyUpdates").configure {
        val regex = "^[0-9,.v-]+(-r)?$".toRegex()
        val stableList = listOf("RELEASE", "FINAL", "GA")

        rejectVersionIf {
            val stableKeyword = stableList.any { candidate.version.uppercase().contains(it) }
            val isStable = stableKeyword || regex.matches(candidate.version)
            isStable.not()
        }
    }
}

dependencies {
    subprojects.forEach {
        kover(it)
    }
}



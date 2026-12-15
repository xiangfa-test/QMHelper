plugins {
    alias(libs.plugins.agp.app) apply false
    alias(libs.plugins.kotlin) apply false
}

tasks.register<Delete>("clean") {
    group = "build"
    rootProject.allprojects.forEach {
        delete(it.projectDir.resolve(".gradle"))
        delete(it.projectDir.resolve(".cxx"))
        delete(it.layout.buildDirectory)
    }
}
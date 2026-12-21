rootProject.name = "worker-kmp"

pluginManagement {
    includeBuild("build-logic")
    repositories {
        google()
        mavenCentral()
        // Compose MP dev repo — serves ONLY org.jetbrains.compose* artifacts. The content filter is
        // mandatory: without it Gradle queries this repo for EVERY plugin marker, and an adverse
        // response (JetBrains Space returns 401 for a missing path in CI; the host is unreachable in
        // some sandboxes) aborts marker resolution for plugins that live on the Gradle Plugin Portal
        // (e.g. com.diffplug.spotless), failing the whole build at configuration time.
        maven {
            url = uri("https://maven.pkg.jetbrains.space/public/p/compose/dev")
            content { includeGroupByRegex("org\\.jetbrains\\.compose.*") }
        }
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.PREFER_SETTINGS)
    repositories {
        google()
        mavenCentral()
        // Same content filter as pluginManagement (above): restrict compose-dev to JetBrains
        // Compose/Skiko groups. Without it Gradle queries this repo for unrelated modules — e.g.
        // org.nodejs:node for the wasmJs toolchain — and an adverse response aborts resolution
        // before the dedicated Node.js/Yarn/Binaryen repos (which ARE content-filtered) are reached.
        maven {
            url = uri("https://maven.pkg.jetbrains.space/public/p/compose/dev")
            content { includeGroupByRegex("org\\.jetbrains\\.(compose|skiko).*") }
        }
        ivy {
            name = "Node.js"
            setUrl("https://nodejs.org/dist")
            patternLayout {
                artifact("v[revision]/[artifact](-v[revision]-[classifier]).[ext]")
                ivy("v[revision]/ivy.xml")
            }
            metadataSources { artifact() }
            content { includeModule("org.nodejs", "node") }
        }
        ivy {
            name = "Yarn"
            setUrl("https://github.com/yarnpkg/yarn/releases/download")
            patternLayout {
                artifact("v[revision]/[artifact](-v[revision]).[ext]")
            }
            metadataSources { artifact() }
            content { includeModule("com.yarnpkg", "yarn") }
        }
        // worker-kmp-cmp-launchers-03: wasmJs sample's executable() distribution
        // needs binaryen for the wasm-opt pass. Standard Compose Multiplatform
        // wasmJs setup — pulls binaryen from GitHub releases.
        ivy {
            name = "Binaryen"
            setUrl("https://github.com/WebAssembly/binaryen/releases/download")
            patternLayout {
                artifact("version_[revision]/[artifact]-version_[revision]-[classifier].[ext]")
            }
            metadataSources { artifact() }
            content { includeModule("com.github.webassembly", "binaryen") }
        }
    }
}

include(":cmp-worker-kmp")
include(":cmp-worker-desktop")
include(":cmp-worker-android")
include(":cmp-worker-compose")
include(":cmp-worker-compose-all")
include(":cmp-worker-app-annotations")
include(":cmp-worker-app-ksp")
// :cmp-worker-app-plugin moved to build-logic/worker-app-plugin/ per kmp-product-flavors
// pattern. Published via the dedicated module-path publish workflow job.
include(":cmp-worker-web")
include(":cmp-worker-test")
include(":cmp-worker-ios")
include(":cmp-worker-koin")
include(":cmp-worker-sync")
include(":cmp-worker-scheduler")
include(":cmp-worker-store5")
include(":cmp-worker-storeflow")
include(":samples:cmp-worker-sample")
include(":samples:cmp-worker-sample-android")
include(":samples:cmp-worker-sample-compose-store")
include(":samples:cmp-worker-sample-sync-module")
include(":samples:cmp-worker-sample-zero-anchor")
include(":cmp-worker-bench")
include(":cmp-worker-desktop-daemon")
include(":cmp-worker-web-push")

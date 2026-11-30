plugins {
    id("com.android.dynamic-feature")
}

android {
    namespace = "ai.boldkeys.parakeetruntime"
    compileSdk = 36

    defaultConfig {
        minSdk = 33
        externalNativeBuild {
            cmake {
                arguments += listOf(
                    "-DCMAKE_BUILD_TYPE=Release", "-DANDROID_STL=c++_static", "-DANDROID_SUPPORT_FLEXIBLE_PAGE_SIZES=ON",
                )
            }
        }
    }
    externalNativeBuild { cmake { path = file("src/main/CMakeLists.txt") } }
}

dependencies {
    implementation(project(":app"))
}

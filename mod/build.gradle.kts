plugins {
    id("net.fabricmc.fabric-loom") version "1.20.2"
    `java-library`
}

val minecraftVersion = property("minecraft_version") as String
val loaderVersion = property("loader_version") as String
val fabricApiVersion = property("fabric_api_version") as String

base {
    archivesName.set("${property("archives_base_name")}-mc$minecraftVersion")
}

java {
    toolchain {
        languageVersion.set(JavaLanguageVersion.of(25))
    }
    withSourcesJar()
}

repositories {
    exclusiveContent {
        forRepository { maven("https://api.modrinth.com/maven") { name = "Modrinth" } }
        filter { includeGroup("maven.modrinth") }
    }
}

dependencies {
    minecraft("com.mojang:minecraft:$minecraftVersion")
    // Distant Horizons API only for compiling; the mod is optional and never shipped inside Metality.
    // 3.5.0-26.4.1, sha1 0a19a29760b2bef21fb5eeab5a3b69f6692e2ef9 (the jar in the Pumpkin client pack).
    compileOnly("maven.modrinth:distanthorizons:3.5.0-26.4.1")
    implementation("net.fabricmc:fabric-loader:$loaderVersion")
    implementation("net.fabricmc.fabric-api:fabric-api:$fabricApiVersion")

    api(project(":api"))
    implementation(project(":core"))
    include(project(":api"))
    include(project(":core"))

    testImplementation("org.junit.jupiter:junit-jupiter:5.11.4")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

tasks.processResources {
    inputs.property("version", project.version)
    inputs.property("minecraftVersion", minecraftVersion)
    inputs.property("loaderVersion", loaderVersion)
    filesMatching("fabric.mod.json") {
        expand("version" to project.version, "minecraftVersion" to minecraftVersion, "loaderVersion" to loaderVersion)
    }
}

tasks.withType<JavaCompile>().configureEach {
    options.encoding = "UTF-8"
    options.release.set(25)
}

tasks.test {
    dependsOn(":core:buildNativeMetalCore")
    useJUnitPlatform()
    jvmArgs("--enable-native-access=ALL-UNNAMED")
    val coreDylib = project(":core").layout.buildDirectory.file("cmake-native/libmetality_native.dylib")
    systemProperty("metality.native.dylib", coreDylib.get().asFile.absolutePath)
    systemProperty("metality.example.pack", rootProject.file("sdk/examples/aurora-tbdr").absolutePath)
    systemProperty("metality.legacy.example.pack", rootProject.file("sdk/examples/iris-aurora-legacy").absolutePath)
    systemProperty("metality.meteor.std.pack", rootProject.file("shaderpacks/meteor-dusk").absolutePath)
    systemProperty("metality.meteor.rt.pack", rootProject.file("shaderpacks/meteor-zenith").absolutePath)
    systemProperty("metality.meteor.dusk.pack", rootProject.file("shaderpacks/meteor-dusk").absolutePath)
    systemProperty("metality.meteor.zenith.pack", rootProject.file("shaderpacks/meteor-zenith").absolutePath)
    systemProperty("metality.api.classes", project(":api").layout.buildDirectory.dir("classes/java/main").get().asFile.absolutePath)
    systemProperty("metality.core.classes", project(":core").layout.buildDirectory.dir("classes/java/main").get().asFile.absolutePath)
}

loom {
    runs {
        named("client") {
            val clientVmArgs = mutableListOf(
                "--enable-native-access=ALL-UNNAMED",
                "-Dmetality.enableEdr=true",
                "-Dmetality.enableRenderPearlBackend=true"
            )
            listOf("metalityProfileFrames", "metalityAutoBench", "metalityBenchPhase", "metalityBenchCave", "metalityBenchRefl", "metalityBenchGlass", "metalityBenchVisualTour", "metalityShaderPack").forEach { prop ->
                val v = findProperty(prop)?.toString()?.trim()
                if (!v.isNullOrEmpty()) {
                    val sysKey = when (prop) {
                        "metalityProfileFrames" -> "metality.profileFrames"
                        "metalityAutoBench" -> "metality.autoBench"
                        "metalityBenchPhase" -> "metality.benchPhase"
                        "metalityBenchCave" -> "metality.benchCave"
                        "metalityBenchRefl" -> "metality.benchRefl"
                        "metalityBenchGlass" -> "metality.benchGlass"
                        "metalityBenchVisualTour" -> "metality.benchVisualTour"
                        "metalityShaderPack" -> "metality.shaderpack"
                        else -> prop
                    }
                    clientVmArgs.add("-D$sysKey=$v")
                }
            }
            vmArgs(*clientVmArgs.toTypedArray())
        }
    }
}

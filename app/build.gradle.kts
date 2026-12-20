import java.security.MessageDigest

plugins {
    alias(libs.plugins.android.application)
}

val cfgTargetPackage: String = providers.gradleProperty("target.package").get()
val cfgModuleId: String = providers.gradleProperty("module.id").get()
val cfgModuleName: String = providers.gradleProperty("module.name").get()
val cfgModuleAuthor: String = providers.gradleProperty("module.author").get()
val cfgModuleDescription: String = providers.gradleProperty("module.description").get()
val cfgXposedApiMin: Int = providers.gradleProperty("xposed.api.min").get().toInt()
val cfgXposedApiTarget: Int = providers.gradleProperty("xposed.api.target").get().toInt()
val versionNameProvider = providers.gradleProperty("version.name")
val versionCodeProvider = providers.gradleProperty("version.code").map(String::toInt)

/** Hash of every file under a directory (paths and contents), so a local build id follows the sources. */
abstract class SourceTreeHash : ValueSource<String, SourceTreeHash.Params> {
    interface Params : ValueSourceParameters {
        val root: DirectoryProperty
    }

    override fun obtain(): String {
        val root = parameters.root.get().asFile
        val md = MessageDigest.getInstance("SHA-256")
        root.walkTopDown().filter { it.isFile }
            .map { it.relativeTo(root).invariantSeparatorsPath to it }
            .sortedBy { it.first }
            .forEach { (rel, f) ->
                md.update(rel.toByteArray())
                md.update(0.toByte())
                md.update(f.readBytes())
                md.update(0.toByte())
            }
        return "dev-" + md.digest().take(8).joinToString("") { b -> "%02x".format(b) }
    }
}

// Unique per build: CI passes -Pbuild.id=<git SHA>; local builds use a hash of app/src/main, so a
// changed resolver never reads a cache written by an older local build. Part of the resolver cache key.
val buildIdProvider =
    providers.gradleProperty("build.id").orElse(
        providers.of(SourceTreeHash::class) { parameters.root.set(layout.projectDirectory.dir("src/main")) },
    )

android {
    namespace = "io.github.ih8legal.chillcabin"
    compileSdk {
        version =
            release(37) {
                minorApiLevel = 1
            }
    }

    defaultConfig {
        applicationId = cfgModuleId
        minSdk = 32
        targetSdk = 36
        versionCode = versionCodeProvider.get()
        versionName = versionNameProvider.get()

        buildConfigField("String", "TARGET_PACKAGE", "\"$cfgTargetPackage\"")
        buildConfigField("String", "BUILD_ID", "\"${buildIdProvider.get()}\"")

    }

    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }

    buildFeatures {
        buildConfig = true
    }

    // One shared key for every build, so any build installs over any other. CI supplies it from
    // GitHub secrets; with nothing supplied (a fresh clone, a fork pull request) debug builds use
    // the default debug key, and release builds come out unsigned.
    signingConfigs {
        val keystorePath = providers.environmentVariable("KEYSTORE_PATH").orNull
        if (!keystorePath.isNullOrBlank()) {
            create("shared") {
                storeFile = file(keystorePath)
                storePassword = providers.environmentVariable("KEYSTORE_PASSWORD").get()
                keyAlias = providers.environmentVariable("KEY_ALIAS").get()
                keyPassword = providers.environmentVariable("KEY_PASSWORD").get()
            }
        }
    }

    buildTypes {
        debug {
            signingConfigs.findByName("shared")?.let { signingConfig = it }
        }

        release {
            signingConfigs.findByName("shared")?.let { signingConfig = it }
            // Kept off on purpose: every hook here is reflection against the wallpaper app, and the module
            // is small enough that shrinking buys nothing but a harder-to-read stack trace.
            isMinifyEnabled = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
    }

    packaging {
        resources {
            merges += "META-INF/xposed/**"
            excludes +=
                listOf(
                    "META-INF/AL2.0",
                    "META-INF/LGPL2.1",
                    "META-INF/LICENSE*",
                    "META-INF/NOTICE*",
                    "META-INF/DEPENDENCIES",
                    "META-INF/*.version",
                    "META-INF/*.kotlin_module",
                    "kotlin/**",
                    "DebugProbesKt.bin",
                )
        }
    }
}

kotlin {
    jvmToolchain(21)
}

dependencies {
    compileOnly(libs.libxposed.api)
    implementation(libs.libxposed.service)
    implementation(libs.dexkit)
    testImplementation(libs.junit)
    testImplementation(libs.org.json)
}

abstract class GenerateXposedModuleProp : DefaultTask() {
    @get:Input
    abstract val moduleId: Property<String>

    @get:Input
    abstract val moduleName: Property<String>

    @get:Input
    abstract val moduleAuthor: Property<String>

    @get:Input
    abstract val moduleDescription: Property<String>

    @get:Input
    abstract val moduleVersionName: Property<String>

    @get:Input
    abstract val moduleVersionCode: Property<Int>

    @get:Input
    abstract val moduleMinApiVersion: Property<Int>

    @get:Input
    abstract val moduleTargetApiVersion: Property<Int>

    @get:Input
    abstract val targetPackage: Property<String>

    @get:OutputDirectory
    abstract val outputDir: DirectoryProperty

    @TaskAction
    fun generate() {
        val moduleProp = outputDir.get().file("META-INF/xposed/module.prop").asFile
        moduleProp.parentFile.mkdirs()
        moduleProp.writeText(
            """
            id=${moduleId.get()}
            name=${moduleName.get()}
            version=${moduleVersionName.get()}
            versionCode=${moduleVersionCode.get()}
            author=${moduleAuthor.get()}
            description=${moduleDescription.get()}
            minApiVersion=${moduleMinApiVersion.get()}
            targetApiVersion=${moduleTargetApiVersion.get()}
            staticScope=true
            exceptionMode=protective
            autoHotReload=true
            """.trimIndent() + "\n",
        )
        outputDir.get().file("META-INF/xposed/scope.list").asFile.writeText(
            targetPackage.get() + "\n",
        )
    }
}

val generateXposedModuleProp =
    tasks.register<GenerateXposedModuleProp>("generateXposedModuleProp") {
        moduleId.set(cfgModuleId)
        moduleName.set(cfgModuleName)
        moduleAuthor.set(cfgModuleAuthor)
        moduleDescription.set(cfgModuleDescription)
        moduleVersionName.set(versionNameProvider)
        moduleVersionCode.set(versionCodeProvider)
        moduleMinApiVersion.set(cfgXposedApiMin)
        moduleTargetApiVersion.set(cfgXposedApiTarget)
        targetPackage.set(cfgTargetPackage)
    }

androidComponents {
    onVariants { variant ->
        variant.sources.resources?.addGeneratedSourceDirectory(
            generateXposedModuleProp,
            GenerateXposedModuleProp::outputDir,
        )
    }
}

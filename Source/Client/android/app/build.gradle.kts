// The Last Gate for Android: the C client (../../*.c, built by CMakeLists.txt with
// SDL2 and libpng from deps/) plus a Jetpack Compose touch interface.
// Run ../fetch-deps.sh once before the first build.
plugins {
	id("com.android.application")
	id("org.jetbrains.kotlin.plugin.compose")
}

val gameAssets = layout.buildDirectory.dir("generated/gameAssets")

// ./gradlew -PnoMapExtras ...: leave out keeping the explored map between runs
// (TLG_NO_MAP_EXTRAS, ../platform.h)
val noMapExtras = (findProperty("noMapExtras") as String?)?.let { it != "false" } ?: false

// ./gradlew -PgameData=vanilla ...: the graphics and sounds that came with this source
// (Resources/Packaged Files) instead of the live server's (Resources/Server Files)
val gameData = (findProperty("gameData") as String?) ?: "server"

android {
	namespace = "com.thelastgate.client"
	compileSdk { version = release(37) { minorApiLevel = 2 } }
	ndkVersion = "29.0.14206865"

	defaultConfig {
		applicationId = "com.thelastgate.client"
		minSdk = 26
		targetSdk = 36
		versionCode = 5
		versionName = "1.4.0"
		ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a", "x86_64") }
		externalNativeBuild {
			cmake { arguments += listOf("-DANDROID_STL=c++_shared", "-DTLG_NO_MAP_EXTRAS=${if (noMapExtras) 1 else 0}") }
		}
	}

	// Release signing: the keystore named by TLG_KEYSTORE_FILE (with TLG_KEYSTORE_PASSWORD,
	// TLG_KEY_ALIAS, TLG_KEY_PASSWORD), as GitHub Actions sets them from the repo's secrets.
	// Without them a release build is signed with the debug key, so it still installs.
	val releaseKeystore = System.getenv("TLG_KEYSTORE_FILE")?.takeIf { it.isNotEmpty() }?.let { file(it) }
	signingConfigs {
		if (releaseKeystore != null) {
			create("release") {
				storeFile = releaseKeystore
				storePassword = System.getenv("TLG_KEYSTORE_PASSWORD")
				keyAlias = System.getenv("TLG_KEY_ALIAS")
				keyPassword = System.getenv("TLG_KEY_PASSWORD")
			}
		}
	}

	buildTypes {
		release {
			isMinifyEnabled = false
			signingConfig = signingConfigs.getByName(if (releaseKeystore != null) "release" else "debug")
		}
	}

	externalNativeBuild {
		cmake {
			path = file("CMakeLists.txt")
			version = "3.31.6"
		}
	}

	sourceSets {
		getByName("main") {
			java.directories.add("../deps/sdl-java")	// SDL's Java side (fetch-deps.sh)
			assets.directories.add(gameAssets.get().asFile.path)
		}
	}

	androidResources {
		noCompress += listOf("dat", "idx", "png", "wav", "ogg")	// unpacked on first launch: faster as they are
	}

	buildFeatures { compose = true }

	compileOptions {
		sourceCompatibility = JavaVersion.VERSION_17
		targetCompatibility = JavaVersion.VERSION_17
	}
}

kotlin { jvmToolchain(17) }

// the graphics and sounds from Resources/, as the iOS app's "Bundle game data" phase
val bundleGame by tasks.registering(Exec::class) {
	val script = rootProject.file("bundle-game.sh")
	inputs.file(script)
	inputs.file(rootProject.file("../make_pnglib.py"))
	inputs.file(rootProject.file("../quest-marks.json"))
	inputs.files(rootProject.file("../default.map"))	// the explored map (files: it may be missing)
	inputs.property("gameData", gameData)
	inputs.dir(rootProject.file("../../../Resources/" + if (gameData == "vanilla") "Packaged Files" else "Server Files"))
	outputs.dir(gameAssets)
	environment("TLG_GAME_DATA", gameData)
	commandLine(script.path, gameAssets.get().asFile.path)
}
tasks.named("preBuild") { dependsOn(bundleGame) }

dependencies {
	val bom = platform("androidx.compose:compose-bom:2026.11.01")
	implementation(bom)
	implementation("androidx.activity:activity-compose:1.13.0")
	implementation("androidx.compose.ui:ui")
	implementation("androidx.compose.foundation:foundation")
	implementation("androidx.compose.material3:material3")
	implementation("androidx.lifecycle:lifecycle-runtime-compose:2.10.0")
	implementation("androidx.core:core-ktx:1.17.0")
}

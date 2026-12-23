// :core – the part of OnPath that knows no Android: plain Kotlin on the JVM (module rules: .claude/rules/ui.md, docs/design/umbau-phase-2.md). Package
// names are the app's (com.onpath.app.<pkg>): a package may live in :core and in :app. Tests run here without the
// Android build ("core tests in about a minute"). Dependencies: only what the moved code uses.
plugins {
    id("org.jetbrains.kotlin.jvm")
    id("ru.vyarus.animalsniffer")
}

kotlin {
    compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) }
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

// test helpers shared with :app's tests (Sources.kt ...): the same folder is a test source dir of :app too
sourceSets.test { kotlin.srcDir("src/testkit/kotlin") }

dependencies {
    // Android API 26 (minSdk): :core compiles against the JDK, so a JDK-only call (InputStream.readAllBytes, ...) would
    // compile, pass the JVM tests and crash on Android 8-12. Animal Sniffer checks the main classes against this signature
    // (check / :core:test run it, so gate.sh does too). The app uses no core library desugaring: the plain signature.
    signature("com.toasttab.android:gummy-bears-api-26:0.12.0@signature")
    // the texts; Gradle picks the JVM variant here and the Android variant for :app (one copy in the APK)
    api(project(":strings"))
    api("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.9.0")
    api("com.google.code.gson:gson:2.10.1")
    // Android has org.json built in: compile against the jar, never ship it
    compileOnly("org.json:json:20240303")
    // BRouter, until :engine-brouter exists: the app's own jars
    compileOnly(fileTree(mapOf("dir" to "../app/libs", "include" to listOf("*.jar"))))

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
    testImplementation("org.xerial:sqlite-jdbc:3.46.1.3")
    testImplementation(fileTree(mapOf("dir" to "../app/libs", "include" to listOf("*.jar"))))
}

animalsniffer {
    sourceSets = listOf(project.sourceSets.main.get())  // main only: tests run on the JVM
    // org.json is built into Android: the jar is compile-only here, so it must NOT count as "known" classes - the check has
    // to compare every org.json call with Android's own org.json (which lacks put(String, float), toMap(), isEmpty() ...).
    // The BRouter jars (compileOnly, in the app's APK) stay on the classpath, so btools.* needs no ignore.
    excludeJars("json-*")
}
tasks.test { dependsOn("animalsnifferMain")

    // like :app (app/build.gradle.kts testOptions): UTC, English, the texts straight from the XML files
    systemProperty("user.timezone", "UTC")
    systemProperty("user.language", "en")
    systemProperty("user.country", "US")
    systemProperty("onpath.stringsDir", rootProject.file("strings/src/commonMain/composeResources").absolutePath)

    // Tests here read source text of the other modules (testkit Sources.kt, "the host says X" guards), assets, the strings and the
    // web-ready list as files. Gradle cannot see that: without these inputs an app-only change left this task UP-TO-DATE and the
    // gate green over a red test (2026-11-30, PlanRecalcWiringTest on 2a7b7b6d1). The list is measured (strace of a full run: nothing else outside the module was opened); a new file a test reads goes here.
    inputs.files(
        "../app/src/main/java", "../app/src/main/AndroidManifest.xml", "../app/src/main/assets/brouter", "../app/src/main/assets/style", "../app/src/main/assets/search",
        "../app/src/main/assets/sprites", "../core/src/main/kotlin", "../state/src/main/kotlin", "../state/web-ready.txt",
        "../strings/src/commonMain/composeResources", "../tools/suggest-poc/settings.json", "../web/engine/src/main/kotlin",
        "../web/engine/core-excludes.txt",
    ).withPropertyName("filesReadByTests").withPathSensitivity(PathSensitivity.RELATIVE)
}

// Single test runs: `:app:testDebugUnitTest --tests X` also runs the whole :core:test first (the dependency below);
// `-Ponpath.coreTests=explicit` switches that off (tools/ci/gate.sh does, and names :core:test with its own filter).
// The name CI knows: `./gradlew testDebugUnitTest` (unit.yml) picks this up beside the app's own. :app:testDebugUnitTest
// (release.yml, the gate) depends on :core:test (app/build.gradle.kts), so a `--tests` filter on the app task never
// reaches the core task and cannot fail it.
tasks.register("testDebugUnitTest") { dependsOn(tasks.test) }

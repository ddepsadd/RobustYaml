import com.jetbrains.plugin.structure.base.utils.isFile
import groovy.ant.FileNameFinder
import org.apache.tools.ant.taskdefs.condition.Os
import org.jetbrains.intellij.platform.gradle.Constants
import org.jetbrains.intellij.platform.gradle.TestFrameworkType
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("java")
    alias(libs.plugins.kotlinJvm)
    id("org.jetbrains.intellij.platform") version "2.18.1"     // See https://github.com/JetBrains/intellij-platform-gradle-plugin/releases
    id("me.filippov.gradle.jvm.wrapper") version "0.14.0"
}

jvmWrapper {
    linuxX64JvmUrl = "https://download.oracle.com/java/25/archive/jdk-25.0.3_linux-x64_bin.tar.gz"
    linuxAarch64JvmUrl = "https://download.oracle.com/java/25/archive/jdk-25.0.3_linux-aarch64_bin.tar.gz"
    macX64JvmUrl = "https://download.oracle.com/java/25/archive/jdk-25.0.3_macos-x64_bin.tar.gz"
    macAarch64JvmUrl = "https://download.oracle.com/java/25/archive/jdk-25.0.3_macos-aarch64_bin.tar.gz"
    windowsX64JvmUrl = "https://download.oracle.com/java/25/archive/jdk-25.0.3_windows-x64_bin.zip"
}

val isWindows = Os.isFamily(Os.FAMILY_WINDOWS)
extra["isWindows"] = isWindows

val DotnetSolution = providers.gradleProperty("DotnetSolution").get()
val BuildConfiguration = providers.gradleProperty("BuildConfiguration").get()
val ProductVersion = providers.gradleProperty("ProductVersion").get()
val DotnetPluginId = providers.gradleProperty("DotnetPluginId").get()
val RiderPluginId = providers.gradleProperty("RiderPluginId").get()
val PublishToken = providers.gradleProperty("PublishToken").get()

// The two halves of the plugin take their platform version from different files — the frontend from
// ProductVersion above, the backend from SdkVersion in `src/dotnet/Plugin.props` — and until now a
// comment was all that held them together. Drift hides itself in the worst possible way: WaveVersion
// is cut out of SdkVersion by string surgery in Directory.Build.props, so a backend left on the
// previous SDK declares the previous wave, the host will not load it, and every hover, completion
// and typed check that needs a C# type simply goes quiet — which is exactly how this plugin looks
// while the backend is merely warming up. Only the leading branch is compared: the SDK carries a
// package revision of its own (2026.3.0.2), and ProductVersion may carry an EAP suffix.
val SdkVersion = Regex("<SdkVersion>([^<]+)</SdkVersion>")
    .find(file("src/dotnet/Plugin.props").readText())
    ?.groupValues?.get(1)
    ?: throw GradleException("No <SdkVersion> in src/dotnet/Plugin.props")

fun branchOf(version: String): String? = Regex("""^\d+\.\d+""").find(version)?.value

if (branchOf(ProductVersion) == null || branchOf(ProductVersion) != branchOf(SdkVersion)) {
    throw GradleException(
        "Platform versions disagree: ProductVersion=$ProductVersion (gradle.properties) against " +
            "SdkVersion=$SdkVersion (src/dotnet/Plugin.props). Raise both, or the backend is built " +
            "against an SDK the host will not load.",
    )
}

// The build branch of the platform — 2026.3 is 263 — and the cap the descriptor declares on it. The
// plugin stands on internal APIs of Rider, and a release line breaks them even within itself: 1.0.1,
// built for 2026.2 and capped nowhere, loaded into 2026.3 and left Solution Explorer spinning on a
// constructor that had changed. With `until-build` a newer Rider disables the plugin as incompatible
// instead; the next line is built and tried first, then allowed.
val PlatformBranch = branchOf(ProductVersion)!!.split('.').let { (year, minor) -> "${year.toInt() % 100}$minor" }

allprojects {
    repositories {
        maven { setUrl("https://cache-redirector.jetbrains.com/maven-central") }
    }
}

repositories {
    intellijPlatform {
        defaultRepositories()
        jetbrainsRuntime()
    }
}

tasks.wrapper {
    gradleVersion = "9.6.1"
    distributionType = Wrapper.DistributionType.ALL
    distributionUrl = "https://cache-redirector.jetbrains.com/services.gradle.org/distributions/gradle-${gradleVersion}-all.zip"
}

version = providers.gradleProperty("PluginVersion").get()

tasks.processResources {
    from("dependencies.json") { into("META-INF") }
}

sourceSets {
    main {
        java.srcDir("src/rider/main/java")
        kotlin.srcDir("src/rider/main/kotlin")
        resources.srcDir("src/rider/main/resources")
    }
    test {
        kotlin.srcDir("src/rider/test/kotlin")
    }
}

tasks.compileKotlin {
    compilerOptions.jvmTarget.set(JvmTarget.JVM_25)
}

// On Windows prefer the MSBuild shipped with Visual Studio, elsewhere fall back to `dotnet msbuild`.
val visualStudioPath: Provider<String> =
    if (isWindows) {
        providers.exec {
            commandLine("$rootDir\\tools\\vswhere.exe", "-latest", "-property", "installationPath", "-products", "*")
        }.standardOutput.asText.map { it.trim() }
    } else {
        providers.provider { "" }
    }

val msbuildExecutable: Provider<String> = visualStudioPath.map { path ->
    when {
        path.isEmpty() -> "dotnet"
        else -> FileNameFinder().getFileNames("$path\\MSBuild", "**/MSBuild.exe").first()
    }
}

val msbuildArgs: Provider<List<String>> = msbuildExecutable.map { executable ->
    val prefix = if (executable == "dotnet") listOf("msbuild") else listOf("/v:minimal")
    prefix + listOf(DotnetSolution, "/p:Configuration=$BuildConfiguration", "/p:HostFullIdentifier=")
}

val latestChangeNotes: String = Regex("(?s)(-.+?)(?=##|\$)")
    .findAll(file("$rootDir/CHANGELOG.md").readText())
    .mapNotNull { it.groups[1]?.value }
    .firstOrNull()
    .orEmpty()

val compileDotNet = tasks.register<Exec>("compileDotNet") {
    workingDir = rootDir
    executable(msbuildExecutable.get())
    args(msbuildArgs.get() + "/t:Restore;Rebuild")
}

val testDotNet = tasks.register<Exec>("testDotNet") {
    workingDir = rootDir
    executable("dotnet")
    args("test", DotnetSolution, "--logger", "GitHubActions")
}

val packDotNet = tasks.register<Exec>("packDotNet") {
    workingDir = rootDir
    executable(msbuildExecutable.get())
    args(
        msbuildArgs.get() + listOf(
            "/t:Pack",
            "/p:PackageOutputPath=$rootDir/output",
            "/p:PackageReleaseNotes=" + latestChangeNotes
                .replace(Regex("(?s)- "), "• ")
                .replace("`", "")
                .replace(",", "%2C")
                .replace(";", "%3B"),
            "/p:PackageVersion=$version",
        )
    )
}

val copyPluginZip = tasks.register<Copy>("copyPluginZip") {
    from(layout.buildDirectory.file("distributions/${rootProject.name}-${version}.zip"))
    into(layout.projectDirectory.dir("output"))
}

val pushNuGet = tasks.register<Exec>("pushNuGet") {
    workingDir = rootDir
    executable("dotnet")
    args(
        "nuget", "push", "output/${DotnetPluginId}.${version}.nupkg",
        "--api-key", PublishToken,
        "--source", "https://plugins.jetbrains.com",
    )
}

tasks.buildPlugin {
    finalizedBy(copyPluginZip)
}

// Plugins for the sandbox alone — a theme, say — kept out of the repository: `SandboxPlugins` is read
// from ~/.gradle/gradle.properties as a comma-separated list of `id:version`, so CI and other
// contributors never download them. Installing one by hand inside the sandbox does not last:
// `prepareSandbox` is a `Sync` over the plugins directory and wipes whatever it did not put there.
val SandboxPlugins: List<String> = providers.gradleProperty("SandboxPlugins").orNull
    ?.split(',')?.map { it.trim() }?.filter { it.isNotEmpty() }
    .orEmpty()

dependencies {
    intellijPlatform {
        rider(ProductVersion) { useInstaller.set(false) }
        SandboxPlugins.forEach { plugin(it) }
        jetbrainsRuntime()
        bundledPlugin("org.jetbrains.plugins.yaml")
        bundledModule("intellij.rider.rdclient.dotnet")
        // The PSI of C#: `CSharpStringLiteralExpression` is what a reference inside a string
        // literal hangs on, and Rider hangs its own on the same class.
        bundledModule("intellij.rider.languages")
        // 2026.3.2 split the PSI classes out of `intellij.rider.languages` into a module of their own
        // (`CSharpStringLiteralExpression` among them). Same FQNs, same core-module visibility at
        // runtime, so plugin.xml declares neither — declaring this one would bar the plugin from
        // 2026.3.0, where it does not exist.
        bundledModule("intellij.rider.languages.psi")
        // `PsiTreeElementBase`, the base of a structure view node, lives in a module of its own
        // rather than in the platform jars.
        bundledModule("intellij.platform.structureView")
        // The PSI of XML left the platform for the bundled `com.intellij.xml` plugin in 2026.3;
        // the guidebook is XML, and its references hang on `XmlAttributeValue`.
        bundledModule("intellij.xml.psi")
        // The guidebook test parses XML in a mock environment and registers the parser, the lexer
        // and the AST factory by hand; those moved along with the PSI, into modules the plugin
        // itself never references.
        testBundledModule("intellij.xml.parser")
        testBundledModule("intellij.xml.psi.impl")
        testFramework(TestFrameworkType.Platform)
    }
    testImplementation("junit:junit:4.13.2")
}

tasks.runIde {
    // Match Rider's default heap size of 1.5Gb (default for runIde is 512Mb)
    maxHeapSize = "1500m"
    systemProperty("idea.log.debug.categories", "#com.jetbrains.rider.plugins.robustyaml")
}

tasks.patchPluginXml {
    changeNotes.set(latestChangeNotes.replace(Regex("(?s)\r?\n"), "<br />\n"))
    untilBuild.set("$PlatformBranch.*")
}

tasks.prepareSandbox {
    dependsOn(compileDotNet)

    val outputFolder = "${rootDir}/src/dotnet/${DotnetPluginId}/bin/${DotnetPluginId}.Rider/${BuildConfiguration}"
    val dllFiles = listOf(
            "$outputFolder/${DotnetPluginId}.dll",
            "$outputFolder/${DotnetPluginId}.pdb",

            // TODO: add additional assemblies
    )

    dllFiles.forEach({ f ->
        val file = file(f)
        from(file, { into("${rootProject.name}/dotnet") })
    })

    doLast {
        dllFiles.forEach({ f ->
            val file = file(f)
            if (!file.exists()) throw RuntimeException("File ${file} does not exist")
        })
    }
}

// `pushNuGet` is deliberately not wired in: what it would upload is the ReSharper build of the
// backend, and that one is empty — the whole host is under `#if RIDER`, so a Visual Studio user
// would install a plugin that does nothing. On top of that the push runs *after* the zip is already
// published, so a failure there leaves a half-shipped release. The task stays registered: the day
// there are real ReSharper-side features, this is one line again.
tasks.publishPlugin {
    dependsOn(testDotNet)
    dependsOn(tasks.buildPlugin)
    token.set(PublishToken)
}

val riderModel = configurations.consumable("riderModel")

artifacts {
    add(riderModel.name, provider {
        intellijPlatform.platformPath.resolve("lib/rd/rider-model.jar").also {
            check(it.isFile) {
                "rider-model.jar is not found at $riderModel"
            }
        }
    }) {
        builtBy(Constants.Tasks.INITIALIZE_INTELLIJ_PLATFORM_PLUGIN)
    }
}

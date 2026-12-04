import com.android.build.api.variant.BuildConfigField
import com.google.gms.googleservices.GoogleServicesPlugin
import com.google.gms.googleservices.GoogleServicesTask
import java.net.URI
import java.net.URISyntaxException
import java.util.Locale
import javax.xml.parsers.DocumentBuilderFactory
import org.w3c.dom.Element

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

// Evaluator builds (liveEvaluator only) add opt-in Firebase diagnostics. The config file stays
// outside Git; without it the Firebase Gradle plugins are not applied, so ordinary variants carry
// no collector code, resources or metadata.
val evaluatorFirebaseConfigProperty = "licensePlanner.evaluatorFirebaseConfig"
val evaluatorPhaseProperty = "licensePlanner.evaluatorPhase"
val evaluatorFeedbackUrlProperty = "licensePlanner.evaluatorFeedbackUrl"
val evaluatorPhases = setOf("alpha", "beta", "verify")
val evaluatorFirebaseConfig: String? = providers.gradleProperty(evaluatorFirebaseConfigProperty).orNull
val evaluatorPhase: String? = providers.gradleProperty(evaluatorPhaseProperty).orNull
val evaluatorFeedbackUrl: String? = providers.gradleProperty(evaluatorFeedbackUrlProperty).orNull
// Beta's problem-report form prefills the build and device details into these form field IDs.
val evaluatorFeedbackBuildFieldProperty = "licensePlanner.evaluatorFeedbackBuildField"
val evaluatorFeedbackDeviceFieldProperty = "licensePlanner.evaluatorFeedbackDeviceField"
val evaluatorFeedbackBuildField: String? = providers.gradleProperty(evaluatorFeedbackBuildFieldProperty).orNull
val evaluatorFeedbackDeviceField: String? = providers.gradleProperty(evaluatorFeedbackDeviceFieldProperty).orNull
// Opt-in QA builds add the crash and ANR triggers; omitted, the evaluator gets the no-op extras.
val evaluatorQaProperty = "licensePlanner.evaluatorQa"
val evaluatorQa: Boolean = when (val value = providers.gradleProperty(evaluatorQaProperty).orNull) {
    null, "false" -> false
    "true" -> true
    else -> throw GradleException("$evaluatorQaProperty must be true or false (got \"$value\"); omit it for a distribution build.")
}
if (evaluatorFirebaseConfig != null) {
    apply(plugin = "com.google.gms.google-services")
    apply(plugin = "com.google.firebase.crashlytics")
    extensions.configure<GoogleServicesPlugin.GoogleServicesPluginConfig> {
        missingGoogleServicesStrategy = GoogleServicesPlugin.MissingGoogleServicesStrategy.IGNORE
    }
}

/**
 * Fails an evaluator build whose inputs are missing or invalid, before anything is packaged.
 * Diagnostics name the property and never print the Firebase config contents.
 */
abstract class ValidateEvaluatorInputs : DefaultTask() {
    @get:Input
    @get:Optional
    abstract val firebaseConfigPath: Property<String>

    @get:Input
    abstract val repositoryRoot: Property<String>

    @get:Input
    @get:Optional
    abstract val phase: Property<String>

    @get:Input
    @get:Optional
    abstract val feedbackUrl: Property<String>

    @get:Input
    @get:Optional
    abstract val feedbackBuildField: Property<String>

    @get:Input
    @get:Optional
    abstract val feedbackDeviceField: Property<String>

    @get:Input
    abstract val phases: SetProperty<String>

    @TaskAction
    fun validate() {
        val configName = "licensePlanner.evaluatorFirebaseConfig"
        val configPath = firebaseConfigPath.orNull
        if (configPath.isNullOrBlank()) {
            throw GradleException("$configName is required for an evaluator build: pass the path to a google-services.json outside the repository.")
        }
        val config = File(configPath).canonicalFile
        if (!config.isFile || !config.canRead()) {
            throw GradleException("$configName must name a readable google-services.json file.")
        }
        val root = File(repositoryRoot.get()).canonicalFile
        if (config.toPath().startsWith(root.toPath())) {
            throw GradleException("$configName must point outside the repository checkout.")
        }
        val phaseName = "licensePlanner.evaluatorPhase"
        val phaseValue = phase.orNull
        if (phaseValue !in phases.get()) {
            throw GradleException("$phaseName must be one of ${phases.get().sorted().joinToString()}; got '${phaseValue ?: ""}'.")
        }
        val urlName = "licensePlanner.evaluatorFeedbackUrl"
        val url = feedbackUrl.orNull
        if (url == null) {
            if (phaseValue == "beta") {
                throw GradleException("$urlName is required for a beta evaluator build: pass the HTTPS feedback form URL.")
            }
        } else {
            val uri = try {
                URI(url)
            } catch (error: URISyntaxException) {
                null
            }
            if (uri == null || uri.scheme?.lowercase(Locale.ROOT) != "https" || uri.host.isNullOrBlank()) {
                throw GradleException("$urlName must be an absolute https:// URL with a host.")
            }
        }
        listOf(
            "licensePlanner.evaluatorFeedbackBuildField" to feedbackBuildField.orNull,
            "licensePlanner.evaluatorFeedbackDeviceField" to feedbackDeviceField.orNull,
        ).forEach { (name, field) ->
            if (field == null) {
                if (phaseValue == "beta") {
                    throw GradleException("$name is required for a beta evaluator build: pass the form field ID that receives the prefilled value, such as entry.123456789.")
                }
            } else if (!field.matches(Regex("[A-Za-z0-9._-]+"))) {
                throw GradleException("$name must be a form field ID of letters, digits, '.', '_' or '-', such as entry.123456789.")
            }
        }
    }
}

// Public API base URL for the live flavor. Credentials never belong here.
val liveApiBaseUrlProperty = "licensePlanner.apiBaseUrl"
val liveApiBaseUrl: String = providers.gradleProperty(liveApiBaseUrlProperty)
    .getOrElse("http://10.0.2.2:8000/api/v1")
// Release signing uses all four properties or none; none builds an unsigned release.
val releaseSigningProperties = listOf(
    "licensePlanner.releaseStoreFile",
    "licensePlanner.releaseStorePassword",
    "licensePlanner.releaseKeyAlias",
    "licensePlanner.releaseKeyPassword",
).associateWith { providers.gradleProperty(it).orNull }
val hasReleaseSigning = releaseSigningProperties.values.any { it != null }
// Alpha distribution without the release key: sign the evaluator with this machine's debug key.
// Ignored when release signing is configured. Such an APK cannot update a release-signed install.
val evaluatorDebugSigning = providers.gradleProperty("licensePlanner.evaluatorDebugSigning").orNull.let { raw ->
    when (raw) {
        null, "false" -> false
        "true" -> true
        else -> throw GradleException("licensePlanner.evaluatorDebugSigning must be true or false; got '$raw'.")
    }
}
val invalidReleaseSigningProperties = releaseSigningProperties.filterValues { it.isNullOrBlank() }.keys
if (hasReleaseSigning && invalidReleaseSigningProperties.isNotEmpty()) {
    throw GradleException(
        "Release signing needs all four licensePlanner.release* properties, or none for an unsigned " +
            "build. Missing or blank: ${invalidReleaseSigningProperties.joinToString()}",
    )
}
// Release version code. In-place updates need a higher code than the installed APK; the Prod APK
// workflow passes its run number plus a floor at least as high as any locally distributed code.
val versionCodeProperty = "licensePlanner.versionCode"
val maxVersionCode = 2_100_000_000
val appVersionCode: Int = providers.gradleProperty(versionCodeProperty).orNull.let { raw ->
    if (raw == null) {
        1
    } else {
        raw.trim().toIntOrNull()?.takeIf { it in 1..maxVersionCode }
            ?: throw GradleException(
                "$versionCodeProperty must be a whole number from 1 to $maxVersionCode; got '$raw'.",
            )
    }
}
val releaseStoreFile = releaseSigningProperties.getValue("licensePlanner.releaseStoreFile")
val releaseStorePassword = releaseSigningProperties.getValue("licensePlanner.releaseStorePassword")
val releaseKeyAlias = releaseSigningProperties.getValue("licensePlanner.releaseKeyAlias")
val releaseKeyPassword = releaseSigningProperties.getValue("licensePlanner.releaseKeyPassword")

/**
 * Fails a live release whose API URL the packaged release network policy would block: it must be
 * an absolute HTTP(S) URL with a host, and HTTP is allowed only for the policy's cleartext domains.
 * HTTPS hosts are not contacted. Writes the accepted URL for BuildConfig.
 */
abstract class ValidateLiveReleaseApiBaseUrl : DefaultTask() {
    @get:Input
    abstract val propertyName: Property<String>

    @get:Input
    abstract val apiBaseUrl: Property<String>

    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val releaseNetworkPolicy: RegularFileProperty

    @get:OutputFile
    abstract val validatedApiBaseUrl: RegularFileProperty

    @TaskAction
    fun validate() {
        val name = propertyName.get()
        val url = apiBaseUrl.get()
        val uri = try {
            URI(url)
        } catch (error: URISyntaxException) {
            null
        }
        val scheme = uri?.scheme?.lowercase(Locale.ROOT)
        val host = uri?.host?.lowercase(Locale.ROOT)
        if (url.isBlank() || uri == null || !uri.isAbsolute || scheme !in setOf("http", "https") ||
            host.isNullOrBlank()
        ) {
            throw GradleException(
                "$name must be an absolute http:// or https:// API URL with a host for a live " +
                    "release; got '$url'.",
            )
        }
        if (scheme == "http") {
            val cleartextDomains = cleartextDomains()
            val permitted = cleartextDomains.any { (domain, includeSubdomains) ->
                host == domain || (includeSubdomains && host.endsWith(".$domain"))
            }
            if (!permitted) {
                val allowed = cleartextDomains.joinToString { it.first }
                throw GradleException(
                    "$name uses HTTP host '$host', which the release network policy blocks. Use " +
                        (if (allowed.isEmpty()) "an https:// endpoint, for example https://team2.swpp-2026-b.snu.ac.kr/api/v1."
                        else "an allowed HTTP host ($allowed) or an https:// endpoint."),
                )
            }
        }
        validatedApiBaseUrl.get().asFile.writeText(url)
    }

    /** Domains, with their includeSubdomains flag, from domain-configs that permit cleartext. */
    private fun cleartextDomains(): List<Pair<String, Boolean>> {
        val document = DocumentBuilderFactory.newInstance().newDocumentBuilder()
            .parse(releaseNetworkPolicy.get().asFile)
        val configs = document.getElementsByTagName("domain-config")
        return (0 until configs.length).map { configs.item(it) as Element }
            .filter { it.getAttribute("cleartextTrafficPermitted") == "true" }
            .flatMap { config ->
                val children = config.childNodes
                (0 until children.length).map { children.item(it) }
                    .filterIsInstance<Element>()
                    .filter { it.tagName == "domain" }
                    .map {
                        it.textContent.trim().lowercase(Locale.ROOT) to
                            (it.getAttribute("includeSubdomains") == "true")
                    }
            }
    }
}

android {
    namespace = "com.swpp.licenseplanner"
    compileSdk {
        version = release(36)
    }

    defaultConfig {
        applicationId = "com.swpp.licenseplanner"
        minSdk = 26
        targetSdk = 36
        versionCode = appVersionCode
        versionName = "0.1.0"
        buildConfigField("String", "EVALUATOR_PHASE", "\"\"")

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    flavorDimensions += "mode"
    productFlavors {
        // Listed first so Android Studio selects demoDebug by default.
        create("demo") {
            dimension = "mode"
            isDefault = true
            applicationIdSuffix = ".demo"
            versionNameSuffix = "-demo"
            buildConfigField("boolean", "DEMO_MODE", "true")
            buildConfigField("String", "API_BASE_URL", "\"\"")
        }
        create("live") {
            dimension = "mode"
            buildConfigField("boolean", "DEMO_MODE", "false")
            buildConfigField("String", "API_BASE_URL", "\"$liveApiBaseUrl\"")
        }
    }

    signingConfigs {
        create("release") {
            if (hasReleaseSigning) {
                storeFile = file(requireNotNull(releaseStoreFile))
                storePassword = requireNotNull(releaseStorePassword)
                keyAlias = requireNotNull(releaseKeyAlias)
                keyPassword = requireNotNull(releaseKeyPassword)
            }
        }
    }
    buildTypes {
        debug {
            // JVM unit-test JaCoCo reports for CI (create<Flavor>DebugUnitTestCoverageReport).
            enableUnitTestCoverage = true
        }
        release {
            optimization {
                enable = false
            }
            if (hasReleaseSigning) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
        // Release signing, URL check and network policy, plus opt-in diagnostics. Only liveEvaluator
        // is built; the phase is validated before packaging.
        create("evaluator") {
            initWith(getByName("release"))
            matchingFallbacks += "release"
            if (!hasReleaseSigning && evaluatorDebugSigning) signingConfig = signingConfigs.getByName("debug")
            val phase = evaluatorPhase?.takeIf { it in evaluatorPhases } ?: ""
            buildConfigField("String", "EVALUATOR_PHASE", "\"$phase\"")
            // Checked by validateLiveEvaluatorInputs before packaging; empty when not supplied.
            buildConfigField("String", "EVALUATOR_FEEDBACK_URL", "\"${evaluatorFeedbackUrl.orEmpty()}\"")
            buildConfigField("String", "EVALUATOR_FEEDBACK_BUILD_FIELD", "\"${evaluatorFeedbackBuildField.orEmpty()}\"")
            buildConfigField("String", "EVALUATOR_FEEDBACK_DEVICE_FIELD", "\"${evaluatorFeedbackDeviceField.orEmpty()}\"")
        }
    }
    sourceSets {
        // Ordinary builds share the no-op evaluator entry point; the evaluator set has the
        // Firebase one and reuses the release network policy instead of a copy.
        getByName("debug").kotlin.directories += "src/ordinary/java"
        getByName("release").kotlin.directories += "src/ordinary/java"
        getByName("evaluator").res.directories += "src/release/res"
        // Exactly one extras directory: QA triggers on request, otherwise the distribution no-op.
        getByName("evaluator").kotlin.directories +=
            if (evaluatorQa) "src/evaluatorQa/java" else "src/evaluatorDistribution/java"
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    testOptions {
        unitTests.all {
            // RequestMapperTest exports the serialized request here for contract_checks.
            it.systemProperty(
                "licensePlanner.contractCheckDir",
                layout.buildDirectory.dir("contract-check").get().asFile.absolutePath,
            )
        }
    }
}

// The live release takes its BuildConfig URL from the validation task, so every task that
// packages it (assemble, bundle) first rejects a URL the release network policy would block.
androidComponents {
    beforeVariants(selector().withBuildType("evaluator").withFlavor("mode" to "demo")) { variant ->
        variant.enable = false
    }
    onVariants(selector().withFlavor("mode" to "live")) { variant ->
        if (variant.buildType !in setOf("release", "evaluator")) return@onVariants
        val taskName = "validate${variant.name.replaceFirstChar { it.uppercase() }}ApiBaseUrl"
        val validation = tasks.register<ValidateLiveReleaseApiBaseUrl>(taskName) {
            propertyName.set(liveApiBaseUrlProperty)
            apiBaseUrl.set(liveApiBaseUrl)
            releaseNetworkPolicy.set(
                layout.projectDirectory.file("src/release/res/xml/network_security_config.xml"),
            )
            validatedApiBaseUrl.set(
                layout.buildDirectory.file("intermediates/validated-api-base-url/${variant.name}.txt"),
            )
        }
        variant.buildConfigFields?.put(
            "API_BASE_URL",
            validation.flatMap { it.validatedApiBaseUrl }.map { file ->
                BuildConfigField("String", "\"${file.asFile.readText()}\"", null)
            },
        )
    }
}

val validateLiveEvaluatorInputs = tasks.register<ValidateEvaluatorInputs>("validateLiveEvaluatorInputs") {
    evaluatorFirebaseConfig?.let { firebaseConfigPath.set(it) }
    repositoryRoot.set(rootDir.parentFile.absolutePath)
    evaluatorPhase?.let { phase.set(it) }
    evaluatorFeedbackUrl?.let { feedbackUrl.set(it) }
    evaluatorFeedbackBuildField?.let { feedbackBuildField.set(it) }
    evaluatorFeedbackDeviceField?.let { feedbackDeviceField.set(it) }
    phases.set(evaluatorPhases)
}
tasks.matching { it.name == "preLiveEvaluatorBuild" }.configureEach {
    dependsOn(validateLiveEvaluatorInputs)
}
// The evaluator reads its config from the supplied path; every other variant has none. This
// callback is registered after the plugin's, so it overrides the plugin's default search paths.
if (evaluatorFirebaseConfig != null) {
    androidComponents {
        onVariants(selector().withBuildType("evaluator").withFlavor("mode" to "live")) {
            tasks.named<GoogleServicesTask>("processLiveEvaluatorGoogleServices") {
                googleServicesJsonFiles.set(listOf(file(evaluatorFirebaseConfig)))
                missingGoogleServicesStrategy.set(GoogleServicesPlugin.MissingGoogleServicesStrategy.ERROR)
            }
        }
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.okhttp)
    "evaluatorImplementation"(platform(libs.firebase.bom))
    "evaluatorImplementation"(libs.firebase.analytics)
    "evaluatorImplementation"(libs.firebase.crashlytics)
    debugImplementation(libs.androidx.compose.ui.tooling)
    debugImplementation(libs.androidx.compose.ui.test.manifest)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.okhttp.mockwebserver)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    "androidTestDemoImplementation"(libs.androidx.compose.ui.test.junit4)
}

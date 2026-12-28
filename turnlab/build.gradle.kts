import com.android.build.api.instrumentation.*
import org.objectweb.asm.*

plugins {
    id("com.android.application") version "9.5.3"
    id("org.jetbrains.kotlin.plugin.compose") version "2.5.0"
}
android {
    namespace = "lab.turn"
    compileSdk = 37
    compileSdkMinor = providers.gradleProperty("labSdkMinor").orNull?.toInt() ?: 0
    defaultConfig {
        minSdk = providers.gradleProperty("labMinSdk").orNull?.toInt() ?: 33
        targetSdk = 36
    }
    buildFeatures { compose = true }
    if (providers.gradleProperty("hintLab").isPresent) {
        sourceSets["main"].jniLibs.srcDir("build/hintLibs")
    }
    buildTypes {
        getByName("release") {
            signingConfig = signingConfigs.getByName("debug")
            isDebuggable = false
            isMinifyEnabled = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
        }
    }
}
dependencies {
    implementation("androidx.savedstate:savedstate-ktx:1.5.0")
    implementation(platform("androidx.compose:compose-bom:" + providers.gradleProperty("bom").get()))
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.activity:activity-compose:1.13.0")
}




// Optional lab-only, synchronous, non-suspending slices. No modifications to cached AARs.
abstract class LayoutVisitor : AsmClassVisitorFactory<InstrumentationParameters.None> {
    override fun isInstrumentable(classData: ClassData): Boolean {
        val name = classData.className
        return name == "lab.turn.Main" || name.startsWith("androidx.compose.") && name.substringAfterLast('.').substringBefore('$') in
            setOf("PagerLazyLayoutItemProvider", "LazySaveableStateHolder", "PagerMeasureKt", "PagerMeasurePolicyKt", "MeasuredPage", "PagerState",
                "LayoutNodeSubcompositionsState", "MeasureAndLayoutDelegate", "LazyLayoutMeasureScopeImpl")
    }
    override fun createClassVisitor(classContext: ClassContext, nextClassVisitor: ClassVisitor): ClassVisitor {
        val type = classContext.currentClassData.className.substringAfterLast('.')
        return object : ClassVisitor(Opcodes.ASM9, nextClassVisitor) {
            override fun visitMethod(access: Int, name: String, descriptor: String, signature: String?,
                                     exceptions: Array<out String>?): MethodVisitor {
                val out = super.visitMethod(access, name, descriptor, signature, exceptions)
                val method = name.substringBefore('-').substringBefore('$')
                val label = when {
                    type == "PagerLazyLayoutItemProvider" && name == "Item" -> "provider"
                    type == "LazySaveableStateHolder" && name == "SaveableStateProvider" -> "saveable"
                    type == "Main" && descriptor.startsWith("(Llab/turn/Main;Landroidx/compose/ui/Modifier;IILandroidx/compose/runtime/Composer;") -> "content"
                    type == "LayoutNodeSubcompositionsState" && method == "subcompose" &&
                        descriptor.startsWith("(Ljava/lang/Object;") -> "slot"
                    type == "LayoutNodeSubcompositionsState" && method in
                        setOf("takeNodeFromReusables", "disposeOrReuseStartingFromIndex") -> method
                    type.startsWith("LayoutNodeSubcompositionsState$") && method == "measure" -> "subMeasure"
                    type.startsWith("LayoutNodeSubcompositionsState$") && method == "placeChildren" -> "subPlace"
                    type == "MeasureAndLayoutDelegate" && method == "doRemeasure" -> "remeasure"
                    type == "LazyLayoutMeasureScopeImpl" && method == "compose" -> "lazyItem"
                    type.startsWith("PagerMeasurePolicyKt$") && method == "measure" -> "policy"
                    type == "PagerMeasureKt" && method in setOf("measurePager","getAndMeasure","calculatePagesOffsets") -> method
                    type == "MeasuredPage" && method == "place" -> "placePage"
                    type == "PagerState" && name.startsWith("applyMeasureResult") && !name.endsWith("\$default") -> "publish"
                    else -> return out
                }
                return object : MethodVisitor(Opcodes.ASM9, out) {
                    override fun visitCode() {
                        super.visitCode()
                        super.visitLdcInsn("TLF $label")
                        super.visitMethodInsn(Opcodes.INVOKESTATIC,"android/os/Trace","beginSection","(Ljava/lang/String;)V",false)
                    }
                    override fun visitInsn(opcode: Int) {
                        if (opcode in Opcodes.IRETURN..Opcodes.RETURN)
                            super.visitMethodInsn(Opcodes.INVOKESTATIC,"android/os/Trace","endSection","()V",false)
                        super.visitInsn(opcode)
                    }
                    override fun visitMaxs(maxStack: Int, maxLocals: Int) =
                        super.visitMaxs(maxStack + 1, maxLocals)
                }
            }
        }
    }
}

if (providers.gradleProperty("traceLayout").isPresent) {
    androidComponents.onVariants(androidComponents.selector().withBuildType("debug")) {
        it.instrumentation.transformClassesWith(LayoutVisitor::class.java, InstrumentationScope.ALL) {}
    }
}

android.testOptions.unitTests.isIncludeAndroidResources = true
dependencies {
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.16.1")
}

allprojects {
    repositories {
        // 国内镜像优先：新增插件（record / audioplayers / file_picker）首次构建
        // 需要远程拉 AAR，直连 google()/mavenCentral() 会长时间卡在超时重试上。
        // 镜像放前面，google()/mavenCentral() 留作兜底。
        maven { url = uri("https://maven.aliyun.com/repository/google") }
        maven { url = uri("https://maven.aliyun.com/repository/public") }
        maven { url = uri("https://repo.huaweicloud.com/repository/maven/") }
        google()
        mavenCentral()
    }
}

val newBuildDir: Directory =
    rootProject.layout.buildDirectory
        .dir("../../build")
        .get()
rootProject.layout.buildDirectory.value(newBuildDir)

subprojects {
    val newSubprojectBuildDir: Directory = newBuildDir.dir(project.name)
    project.layout.buildDirectory.value(newSubprojectBuildDir)
}
subprojects {
    project.evaluationDependsOn(":app")
}

// file_picker 11.x 的原生实现是 Kotlin（FilePickerPlugin.kt），但它的 build.gradle 写的是
// `if (!isAgp9OrAbove) apply plugin: 'org.jetbrains.kotlin.android'`，指望 AGP 9 的内建 Kotlin
// 接管编译。本项目 gradle.properties 里 android.builtInKotlin=false，内建 Kotlin 并未启用，
// 于是它的 Kotlin 源码根本没人编译，最后在 :app 的 javac 阶段报
// “找不到符号 com.mr.flutter.plugin.filepicker.FilePickerPlugin”。
// Flutter 自身的“缺 KGP 就自动补上”逻辑又被那段条件 apply 的文本骗过去了（静态匹配到关键字），
// 所以这里显式补一次。
subprojects {
    if (name == "file_picker") {
        plugins.withId("com.android.library") {
            pluginManager.apply("org.jetbrains.kotlin.android")
        }
        afterEvaluate {
            // file_picker 只在非 AGP9 分支里设 kotlinOptions.jvmTarget，走 AGP9 分支时没设，
            // KGP 会退回本机 JDK 的默认 target（这里是 25），与 compileOptions 的 17 冲突。
            tasks.withType(org.jetbrains.kotlin.gradle.tasks.KotlinCompile::class.java).configureEach {
                compilerOptions {
                    jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
                }
            }
        }
    }
}

tasks.register<Delete>("clean") {
    delete(rootProject.layout.buildDirectory)
}

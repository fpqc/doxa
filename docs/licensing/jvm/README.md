# JVM component notices

Doxa includes the following libraries for text, documents and SSH.
These notices supplement the license files in the APK.

| Component | Distribution and notice |
| --- | --- |
| CommonMark 0.33.0 | [BSD 2-Clause](CommonMark.txt) from the JAR |
| JSch 2.28.10 | [JSch, JZlib and jBCrypt notices](JSch.txt) from the JAR |
| jsoup 1.24.1 | [MIT](jsoup.txt) from the JAR |
| Bouncy Castle 1.87 | [MIT](BouncyCastle.txt) from bcprov, bcpkix and bcutil for jdk18on |
| SLF4J API and Android 1.7.36 | [MIT](SLF4J.txt) from the [release](https://github.com/qos-ch/slf4j/blob/v_1.7.36/LICENSE.txt) and [Android sources](https://repo.maven.apache.org/maven2/org/slf4j/slf4j-android/1.7.36/slf4j-android-1.7.36-sources.jar) |
| Mammoth 1.13.0 | [BSD 2-Clause](Mammoth.txt) from [Java Mammoth](https://github.com/mwilliamson/java-mammoth/blob/master/LICENSE), as declared by the [release POM](https://repo.maven.apache.org/maven2/org/zwobble/mammoth/mammoth/1.13.0/mammoth-1.13.0.pom) |
| juniversalchardet 2.5.2 | [Source notices and Mozilla Public License](juniversalchardet.txt) from the [published sources](https://repo.maven.apache.org/maven2/com/github/albfernandez/juniversalchardet/2.5.2/juniversalchardet-2.5.2-sources.jar) and [release](https://github.com/albfernandez/juniversalchardet/tree/v2.5.2) |

The [juniversalchardet release manifest](https://repo.maven.apache.org/maven2/com/github/albfernandez/juniversalchardet/2.5.2/juniversalchardet-2.5.2.pom)
also lists the [GNU GPL v3](../native/GPL-3.0.txt) and [GNU LGPL v3](../native/LGPL-3.0.txt)
as alternatives. See the source notices for individual files, including
Gregory Pakosz’s UnicodeBOMInputStream under WTFPL v2.

Doxa also uses the [Apache 2.0](../APACHE-2.0.txt) libraries AndroidX
(including Compose, Material 3, Room and Media3), Kotlin, Kotlinx Coroutines,
Kotlinx Serialization, Coil, OkHttp and ZXing. See the
[version catalog](../../../gradle/libs.versions.toml) and
[Android build](../../../app/build.gradle.kts) for dependency coordinates.

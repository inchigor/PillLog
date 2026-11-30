# Dependency review

The planned license for PillLog source is GPL-3.0-only. The current `releaseRuntimeClasspath` graph is compatible with GPLv3 based on its declared licenses and upstream terms. Third-party code keeps its license.

| Runtime components | License and evidence |
| --- | --- |
| AndroidX, including Compose, Material, Room, and DataStore | Apache-2.0 in resolved POMs. [AndroidX source](https://android.googlesource.com/platform/frameworks/support/) |
| Kotlin standard library, coroutines, serialization, and Kotlin Android runtime artifacts | Apache-2.0 in resolved POMs. [Kotlin](https://github.com/JetBrains/kotlin) · [Kotlinx serialization](https://github.com/Kotlin/kotlinx.serialization) |
| Okio, JetBrains Annotations, JSpecify | Apache-2.0 in resolved POMs. [Okio](https://github.com/square/okio) · [Annotations](https://github.com/JetBrains/java-annotations) · [JSpecify](https://github.com/jspecify/jspecify) |
| Guava ListenableFuture 1.0 | Apache-2.0. The leaf POM inherits the Guava parent declaration. [Guava](https://github.com/google/guava) |
| AndroidX DataStore's relocated Protocol Buffers | BSD-3-Clause in the resolved POM. [AndroidX module license](https://android.googlesource.com/platform/frameworks/support/+/androidx-main/datastore/datastore-preferences-external-protobuf/build.gradle) |

The review covered resolved coordinates, including transitive constraints and platform BOMs. The source review found 117 Apache-2.0 declarations, one BSD-3-Clause declaration, and one Guava child POM with inherited terms. AndroidX Test, JUnit 4.13.2 (EPL-1.0), and Hamcrest Core 1.3 (BSD-3-Clause) are confined to the separately assembled instrumentation APK. Keep that APK out of public releases. The runtime compatibility conclusion does not cover a combined distribution of the test binary. Gradle, AGP, KSP and compilers are build tools and are outside the installed runtime graph. [GPL compatibility guidance](https://www.gnu.org/licenses/license-list.html)

Repeat the runtime review when dependencies change:

```sh
./gradlew :app:dependencies --configuration releaseRuntimeClasspath
```

The app includes [third-party notices and license texts](../licenses/NOTICE.md). Before publishing the binary, retain upstream notices and provide the exact corresponding source and build instructions for the published APK. Archive the resolved dependency list and the corresponding upstream source artifacts or their pinned upstream locations alongside the source tag, and verify their availability.

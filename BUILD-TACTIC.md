# Compilar Tactic en local

Usa macOS o Linux, JDK 21, Android SDK 37 y la versión del NDK indicada por Gradle. Configura ANDROID_HOME. Conserva los archivos de licencia y los recursos del árbol. La primera resolución de dependencias necesita red.

Para reproducir la configuración de la candidata R50 usa HELIBOARD_VERSION_NAME=4.3-beta2-tactic-r50-local y HELIBOARD_VERSION_CODE=20261134 como variables de entorno. Ejecuta `./gradlew :app:assembleRelease -PtacticModernInk=true` desde la raíz. Para API 21 y 22 omite la propiedad y conserva la biblioteca anterior, limitada a páginas de 4 KB. Ambas configuraciones comparten identidad. Verifica los binarios, la firma y las pruebas de tu configuración antes de distribuir.

La firma del propietario, credenciales y cachés locales se excluyen. Para desarrollo usa tu propio emulador y `./gradlew :app:assembleDebug`. Un APK con otra firma no puede actualizar la instalación del propietario. No se garantiza reproducibilidad binaria. Consulta app/build.gradle.kts para las propiedades de firma. Los metadatos de docs/upstream se conservan como archivo histórico.

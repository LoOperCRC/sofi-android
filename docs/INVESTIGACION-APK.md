# Investigación "Hey Sofi" — APK de asistente por voz para Leo

Documento de respaldo propio (agente APK mínima Hey Sofi). Recoge la base técnica, la cadena de
versiones, los respaldos, los hallazgos y las decisiones abiertas, para no depender de ninguna
conversación externa (ChatGPT u otra) que se pueda borrar.

Última actualización: 10 de diciembre de 2026.

## 1. Qué es

APK Android que funciona como asistente por voz tipo "Hey Google" para Leo (POCO X5 Pro 5G,
Android 14, HyperOS). Palabra de activación "Hey Sofi" sin botón y con el teléfono bloqueado,
respuesta hablada, burbuja compacta en vez de la app completa, y opción de ser el asistente del
botón de apagado.

Estado: **v6.6 (diagnóstico) entregada el 7 dic 2026, sin confirmar en el teléfono de Leo**.
Nada de este proyecto se ha probado en un teléfono real desde aquí: todo es verificación
estática (compilación, firma, permisos, versión) y pruebas del modelo en Python.

## 2. Base técnica

- **Base**: fork de **Dicio** (`Stypox/dicio-android`), asistente de voz libre para Android.
  Paquete `org.stypox.dicio`, `applicationId` `com.sofi.dicio`. Compilado en la nube con GitHub
  Actions (workflow `build-sofi.yml`, `workflow_dispatch` por rama). Nunca Gradle local.
- **Palabra de activación**: **OpenWakeWord** (`io/wake/oww/OpenWakeWordDevice.kt`) con tres
  modelos tflite: `melspectrogram.tflite`, `embedding_model.tflite` (ambos de
  dscripka/openWakeWord v0.5.1) y un modelo propio **`hey_sofi.tflite`** entrenado a medida,
  alojado en el release `models-v1` del repo de Leo.
- **Voz**: **Piper** con la voz **es_AR-daniela-high** (la "voz 2" argentina que eligió Leo),
  con descarga de ~124 MB la primera vez desde el release `models-v1`
  (`sofi-voz-v2.zip`), fallback a Android TTS e interruptor en Ajustes ("Voz de Sofi (Daniela)",
  ON por defecto). Se guarda en SharedPreferences `sofi_prefs`, clave `piper_on`.
- **Repositorio**: https://github.com/LoOperCRC/sofi-android (cuenta GitHub de Leo).
  Releases `models-v1`: `hey_sofi.tflite`, `sofi-voz-v2.zip`.

## 3. Cadena de versiones

| Versión | Rama | versionCode | Estado |
|---|---|---|---|
| v6.1 | v6-estable | 24 | base Dicio con "hey sofi" |
| v6.2 | v6-2-overlay | 25 | abre Sofi desde segundo plano con permiso "mostrar sobre otras apps"; **Leo: funciona** |
| v6.3 | v6-3-pill | 26 | burbuja compacta (SofiPillActivity); **Leo: "bastante más estable"**, nueva base |
| v6.4 | v6-4-asistente | 28 | retardo 700 ms antes de escuchar, burbuja se reinicia, VoiceInteractionService para el botón de apagado |
| v6.5 | v6-5-piper | 29 | + voz Piper daniela con fallback e interruptor |
| v6.6 | v6-6-diagnostico | 30 | tarjeta de diagnóstico del wake word en pantalla (puntaje en vivo, pico, contador, estado del servicio, sensibilidad ajustable) |

Runs de GitHub Actions: v6.1 47825639901, v6.2 47828318726, v6.3 47832150455, v6.4 47834649176,
v6.5 47837035086 (intento fallido 47836171795), v6.6 47987306949 (el 47986920628 se canceló por
un cambio de umbral).

Tags: `sofi-v6-funciona`, `sofi-v6.2-funciona`, `sofi-v6.3-funciona`, `sofi-v6.4-funciona`,
`sofi-v6.5`.

Firma digital (debe coincidir en todo APK): SHA256
FD:94:D1:78:D7:5B:D8:1C:02:87:24:A1:D1:F1:08:BD:5E:93:07:41:CE:54:97:F5:DA:1E:7E:5C:84:BC:C4:11.

## 4. Respaldos en el Drive de Leo (macrodesigncr@gmail.com, privados, no compartidos)

Regla permanente de Leo: nunca borrar ni sobrescribir un respaldo; siempre uno de la v6 intacto.

- Sofi-v6-BACKUP-funciona.apk — id `1phdgQ03-bJ2qrod8HI5iCz9-2UH8dxx3`
- Sofi-v6-BACKUP-codigo-fuente.tar.gz
- Sofi-v3.apk
- Sofi-v6.2-BACKUP-funciona.apk y Sofi-v6.2-BACKUP-codigo-fuente.tar.gz
- Sofi-v6.3-BACKUP-funciona.apk y Sofi-v6.3-BACKUP-codigo-fuente.tar.gz
- Sofi-v6.4-BACKUP-funciona.apk y Sofi-v6.4-BACKUP-codigo-fuente.tar.gz
- Sofi-v6.5-BACKUP.apk — id `1jARWBbmw5EzRBiRHfxZzR1cuTiBPDB74`
- Sofi-v6.5-BACKUP-codigo-fuente.tar.gz — id `14ORwu6ApOZ19_i96KgX1wVZPVgU7VDYh`
- Sofi-v6.1.apk, Sofi-v6.2.apk, Sofi-v6.3.apk, Sofi-v6.4.apk, Sofi-v6.5.apk
- Sofi-v6.6.apk (entregada 7 dic) — id `1W2Sh01VcGK7g97cdZPo4RFcGIYceQkRM`
- sofi-release-keystore-BACKUP.jks
- Versiones viejas v1/v2/v4/v5/v6 y HeySofi-v14 a v21; rechazadas Sofi-v7a, v7, v8-candidata

Los APK se entregan solo privados (shared=false) y cada uno pesa menos de 25 MB.

## 5. Hallazgos de investigación sobre bases y motores

- Se evaluaron alternativas de base antes de fijar Dicio: Dicio (`Stypox/dicio-android`) y
  Home Assistant para Android (https://github.com/home-assistant/android,
  https://www.home-assistant.io/voice_control/android/). Dicio ganó por ser un asistente
  completo en el propio teléfono, con skills en español y sin servidor.
- Se descartó "engañar" al chip de hotword del teléfono para que trate "Hey Sofi" como
  "Hey Google": no es posible para una app normal.
- Picovoice/Porcupine: se revisó su estado para wake word propio
  (https://github.com/Picovoice/porcupine/issues/1574); se prefirió OpenWakeWord por ser libre,
  offline y ya integrado en Dicio.
- **Operit AI** (https://github.com/AAswordman/Operit): sugerido por un Dot como alternativa.
  Documenta activación por voz en segundo plano y respuestas habladas, pero su reconocimiento
  local documentado es en inglés y chino, mientras Dicio ya usa OpenWakeWord con modelo propio
  en español. **Decisión: quedarse con Dicio y probar Operit aparte sin desinstalar Dicio**; si
  Operit solo funciona con la app abierta, no cambiar.

## 6. Límites de Android/HyperOS ya identificados

- Android 10+ bloquea abrir una actividad desde segundo plano: por eso v6.2 usa el permiso
  `SYSTEM_ALERT_WINDOW` ("mostrar sobre otras apps") y v6.4 usa notificación de pantalla completa.
- Android 11+ no permite arrancar un servicio en primer plano con micrófono desde
  `BOOT_COMPLETED`: tras reiniciar hay que tocar la notificación "Toque para iniciar el servicio".
  El servicio no se reinicia solo.
- HyperOS/Xiaomi necesita por app: inicio automático, batería "Sin restricciones", mostrar en
  pantalla de bloqueo, ventanas emergentes en segundo plano, y la app fijada en recientes.
- Play Protect bloquea APKs instaladas aparte que piden permisos de lector de notificaciones, SMS
  o accesibilidad: se evitan (también acceso a No molestar).

## 7. Mediciones del modelo de wake word (pruebas propias, 7 dic 2026)

Se replicó en Python el mismo cálculo del motor (mismos tres tflite, misma matemática) y se
probó con audio:

- Silencio: máximo 0.0000.
- Ruido blanco: máximo 0.0008.
- Frases en español sin la palabra ("hola cómo estás", "qué tiempo hace hoy", "enciende la luz por
  favor"): máximo 0.001.
- "hey Sofi" sintetizado con la voz daniela: 0.005 a velocidad normal, 0.43 lento, 0.98 con
  "heyy sofi" alargado.

Conclusión: el modelo no da falsos positivos pero es muy sensible a la pronunciación y a la
velocidad. Por eso el umbral pasó de 0.9 fijo a ajustable con 0.3 por defecto, y v6.6 muestra el
puntaje en pantalla para ver qué alcanza la voz real de Leo.

## 8. Diagnóstico del "no me escucha nunca" (7 dic)

Sin reportes dentro de la app; los registros solo van al logcat de Android. Señales que Leo puede
ver sin PC: la notificación fija "Escuchando la palabra de activación Hey Sofi" (si no está, el
servicio está muerto) y los errores de descarga o carga del modelo en Ajustes.

Causas probables, en orden: (1) tras instalar, el servicio no arranca solo y hay que abrir la app
una vez; (2) tras reiniciar, hay que tocar la notificación de inicio; (3) ahorro de batería de
HyperOS mata la app; (4) permiso de micrófono revocado o en "preguntar cada vez"; (5) umbral
demasiado estricto.

## 9. Pendientes y decisiones abiertas

- Que Leo reporte el puntaje máximo que marca su voz en v6.6: define si basta bajar la sensibilidad
  o si hay que reentrenar el modelo con su voz.
- Bug abierto desde v6.3: con la burbuja abierta, un segundo "hey Sofi" responde "No te entendí,
  ¿podrías repetirlo?" sin dejarlo hablar. Hipótesis: el modelo de reconocimiento ya está cargado
  y escucha la cola de "hey Sofi" (parcialmente mitigado con el retardo de 700 ms en v6.4).
- Botón de apagado como asistente (VoiceInteractionService de v6.4): sin confirmar en el teléfono.
- Respaldar v6.6 (APK y código) cuando haya una versión que Leo confirme que sirve.
- Nunca tocar hosting sin respaldo y confirmación explícita; secretos solo por la bóveda.

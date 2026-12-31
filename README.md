# HRV

Extensión para el Hammerhead Karoo 3 que guarda en la actividad el tiempo entre latidos (intervalos RR) de tu banda de pulso, para analizar después la variabilidad.

**Versión 0.1, de prueba.** Falta comprobar en el Karoo que la app y el propio Karoo pueden usar la misma banda a la vez por Bluetooth.

## Qué hace

- **Usa la banda que ya tienes en Sensores del Karoo.** No hay que buscarla ni volver a añadirla.
- **Trabaja en segundo plano.** Se conecta al iniciar la actividad y se suelta al terminar. Si se corta, se reconecta sola. No depende de que el campo esté en pantalla.
- **Guarda cada latido en el FIT**, con la precisión original de la banda (1/1024 s).
- **Campo RR**, para saber si está funcionando: el último intervalo en ms y los latidos guardados.

## Instalar

1. Abre en el móvil este enlace y compártelo con la app Hammerhead Companion:
   `https://github.com/eduferro26/karoo-hrv-by-claude/releases/latest/download/karoo-hrv.apk`
2. En el Karoo, abre **HRV** desde el menú de apps y pulsa **Bluetooth** para dar el permiso. Tiene que salir tu banda.
3. Añade el campo **RR** a una página de tu perfil.

El Karoo avisa de las versiones nuevas por sí solo.

## Prueba de 10 minutos en casa

Haz los pasos 1 a 3 antes de iniciar la actividad: después, el Karoo no deja abrir los ajustes.

1. Ponte la banda y comprueba que el Karoo muestra el pulso.
2. En **HRV**, comprueba que sale tu banda, **BLUETOOTH** y **PERMITIDO**.
3. Abre el perfil. El campo RR dice **En espera**.
4. Inicia la actividad. En menos de un minuto tiene que decir **Leyendo**, y los latidos tienen que subir. El pulso del Karoo tiene que seguir.
5. A los 3 minutos, pasa a una página sin el campo RR y quédate allí 2 minutos.
6. Vuelve. Los latidos tienen que haber subido unos 2 minutos de pulso (a 80 ppm, unos 160).
7. Aguanta hasta los 10 minutos, termina y guarda la actividad.
8. Descarga el FIT en el Dashboard de Hammerhead: **Rides → «…» → Download FIT**.

| El campo dice | Qué pasa |
|---|---|
| En espera | La actividad no ha empezado |
| Buscando | Aún no llegan latidos de la banda |
| Leyendo | Llegan latidos; el número son los entregados al Karoo para el FIT |
| Sin banda | No hay ninguna banda de pulso activa en Sensores |
| Sin permiso | Falta el permiso de Bluetooth |

## Qué se guarda en el FIT

Campos de desarrollador en el mensaje `record`, uno por segundo grabado:

| Campo | Tipo | Qué es |
|---|---|---|
| `hrv_orden` | uint32 | Número de orden del primer latido del registro |
| `hrv_latidos` | uint8 | Cuántos latidos trae el registro, de 0 a 5 |
| `hrv_rr1` … `hrv_rr5` | uint16 | Intervalos en 1/1024 s, en orden; los que sobran van a 0 |

Para leerlos:

- Si `hrv_orden` se repite y hay latidos, es el mismo registro repetido: cuenta una vez.
- Si salta, ahí faltan latidos. Los de una pausa se numeran, pero no se guardan. Una desconexión salta un número, aunque falten más latidos.
- Si vuelve a empezar en plena actividad, la extensión se ha reiniciado.

Los latidos pueden quedar guardados uno o varios segundos después de ocurrir. El tiempo entre ellos sale de sus intervalos, no de la hora del registro.

## Cómo está organizado

| Archivo | Qué contiene |
|---|---|
| `Rr.kt` | Lectura de los intervalos, cola y numeración, sin Android |
| `RrFit.kt` | Los campos del FIT |
| `Band.kt` | La banda guardada en Sensores |
| `BandConnection.kt` | La conexión Bluetooth y la reconexión |
| `HrvEngine.kt` | Une actividad, banda y FIT |
| `HrvExtension.kt` | El servicio que arranca el Karoo |
| `RrDataType.kt` | El campo de datos |
| `SettingsActivity.kt`, `KarooComponents.kt` | La página de configuración y sus piezas |

Los tests usan datos inventados: tramas de la banda, la cola, la numeración y una banda fingida con pausa, corte y reconexión. También dibujan la configuración y el campo en `app/build/capturas`.

Cada push a la rama por defecto publica una versión con `karoo-hrv.apk` y el `manifest.json` que lee el Karoo para actualizar.

La clave `app/sideload.keystore` es pública a propósito: solo sirve para que cada versión se instale encima de la anterior.

# SpeedMaster GPS
Aplicación Android de velocímetro GPS con estética AMOLED, acentos verde/dorado, modos carro/bicicleta/caminar, lectura dual km/h y mph, métricas de recorrido, trazado GPS local, historial persistente, alerta vibratoria configurable y modo HUD.

## Compilar
GitHub Actions compila el APK de depuración al hacer push a `main`. También puede ejecutarse manualmente desde Actions.

## Notas
- La ubicación se solicita al iniciar una medición y requiere permiso.
- Los datos y el historial se procesan y guardan en el dispositivo.
- El panel dibuja el trazado GPS capturado; esta primera versión no descarga mapas de calles.
- El modo HUD es una vista reflectiva básica; usa un soporte seguro y no interactúes mientras conduces.
- Los colores de borde siguen los rangos acordados, calculados en km/h.

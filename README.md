# IP Scan Movil

App Android que escanea tu red local de forma parecida a IPScan de Windows: descubre
los equipos activos, mide el tiempo de respuesta, resuelve nombres y comprueba
puertos abiertos.

## Descargar el APK

1. Abre la pestana **Actions** de este repositorio.
2. Entra en la ultima ejecucion de **Compilar APK** y espera a que acabe (unos minutos).
3. En la seccion **Artifacts**, descarga **IPScanMovil-apk**.
4. Descomprime el ZIP y pasa `app-debug.apk` al movil para instalarlo.

Ese APK vale para probar la app en tu red. Para publicar en Google Play hace falta
un paquete AAB firmado con tu propia clave.

## Como funciona

- Al abrir, detecta la red Wi-Fi y rellena el rango de IP (puedes cambiarlo a mano).
- Cada equipo se comprueba con ping y con conexiones TCP a los puertos indicados.
- Toca un equipo para copiar su IP o abrir su pagina web.
- El boton **Exportar** comparte los resultados como texto CSV.

## Limitaciones

- Android 10 y posteriores no permiten leer la tabla ARP, asi que la MAC solo aparece
  en equipos que la faciliten por NetBIOS (algunos Windows o NAS).
- Un equipo que bloquee el ping y no responda en los puertos elegidos aparece como inactivo.
- Requiere Android 7 o posterior y no funciona en iPhone.

Usala solo en redes tuyas o en las que tengas permiso.



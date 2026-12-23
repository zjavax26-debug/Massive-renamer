# Massive Renamer

Aplicacion Android ligera para buscar y reemplazar texto en nombres de archivos, nombres de carpetas y contenido de archivos dentro de un directorio.

## Funciones

- Acceso amplio al almacenamiento compartido mediante el permiso especial de Android para administrar todos los archivos.
- Explorador integrado para elegir una carpeta raíz y analizar sus subcarpetas.
- Busqueda sin distinguir mayusculas/minusculas en ASCII, tanto en contenido como en nombres.
- Opciones independientes para renombrar archivos, renombrar carpetas y reemplazar contenido.
- Analisis previo y confirmacion antes de aplicar cambios.
- Busqueda y reemplazo del contenido directamente sobre bytes, por bloques, sin exigir que el archivo completo sea UTF-8 valido.
- Reemplazo directo en las posiciones originales, sin archivos temporales y sin cambiar el tamaño del archivo.
- APK debug generado por GitHub Actions.
- Lista de resultados con archivos y carpetas, ruta completa y cantidad de coincidencias en nombre y contenido.
- Filtro rapido de resultados por nombre o ruta, que funciona sin repetir el analisis.
- Al tocar un resultado se despliegan fragmentos de contexto con la coincidencia dentro del nombre o contenido (hasta 5 fragmentos por archivo).
- El analisis se puede ejecutar con el campo de reemplazo vacio; el texto final se valida al aplicar.

## Opcion "Ignorar binarios"

Cuando esta activada, solo se omiten estas extensiones (sin distinguir mayusculas/minusculas):

- `.exe`, `.bin`, `.so`
- `.png`, `.jpg`, `.bmp`, `.webp`

No se excluye automaticamente ninguna otra extension ni se descarta un archivo por contener bytes no textuales. Por tanto, archivos como `.kotlin_builtins`, `.dat`, `.class`, `.zip` o cualquier otro formato se analizan igualmente si la opcion de reemplazar contenido esta activada.

La busqueda convierte el texto introducido a bytes UTF-8 y compara sin distinguir mayusculas/minusculas las letras ASCII A-Z. Los bytes no ASCII se comparan exactamente. Esto encuentra texto ASCII y UTF-8 incrustado en archivos binarios, pero no cadenas almacenadas en UTF-16 u otras codificaciones.

**Precaucion:** un archivo binario puede contener longitudes, offsets, tablas o indices. Reemplazar una cadena por otra de distinta longitud puede invalidar su estructura. La app realiza el reemplazo literal de bytes, no interpreta ni repara el formato. Conserva una copia de seguridad antes de aplicar cambios sobre archivos binarios.

## Reemplazo de contenido de longitud fija

Cuando se activa el reemplazo dentro del contenido, el texto buscado y el texto nuevo deben tener:
- El mismo numero de caracteres Unicode.
- La misma cantidad de bytes al codificarse como UTF-8.

Por ejemplo, `lasi` puede reemplazarse por `casa`, pero no por `casona`. Esta regla conserva las posiciones y el tamaño del archivo. Los cambios se escriben directamente en el archivo mediante acceso aleatorio, sin crear un archivo temporal.

El analisis se puede ejecutar con el campo "Reemplazar por" vacio. Si hay coincidencias dentro del contenido, el texto final debe cumplir la regla de longitud antes de aplicar. Cambiar solamente el campo "Reemplazar por" no requiere repetir el analisis, siempre que la busqueda, carpeta y opciones de alcance permanezcan iguales. Los nombres finales de archivos y carpetas tambien se calculan al aplicar, usando el texto de reemplazo actual. Si se modifica cualquiera de esos parametros, hay que analizar de nuevo.

La escritura directa no ofrece deshacer automatico. Conserva una copia de seguridad de los archivos importantes antes de aplicar cambios.

## Seguridad y limitaciones

Android restringe determinadas ubicaciones, como `Android/data` y `Android/obb`. La app omite esas carpetas al recorrer el almacenamiento y no sigue enlaces simbolicos.

No hay deshacer automatico en esta version. Conviene revisar el analisis y conservar copias de los archivos importantes antes de aplicar operaciones masivas.

## Compilacion

El workflow compila la version actual de la rama `main`.

Se puede compilar desde Android Studio o mediante el workflow Android Debug APK en GitHub Actions. El artefacto se publica como APK debug.

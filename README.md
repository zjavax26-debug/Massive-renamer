# Massive Renamer

Aplicacion Android ligera para buscar y reemplazar texto en nombres de archivos, nombres de carpetas y contenido de archivos dentro de un directorio.

## Funciones de la primera version

- Acceso amplio al almacenamiento compartido mediante el permiso especial de Android para administrar todos los archivos.
- Explorador integrado para elegir la carpeta raíz y analizar sus subcarpetas.
- Reemplazo literal y sensible a mayusculas/minusculas.
- Opciones independientes para renombrar archivos, renombrar carpetas y reemplazar contenido.
- Analisis previo para revisar las operaciones antes de aplicarlas.
- Deteccion de binarios por extension, bytes de control y validez UTF-8.
- Reemplazo de contenido por bloques y escritura temporal para evitar dejar archivos parcialmente escritos.
- APK debug generado por GitHub Actions.

## Seguridad y limitaciones

El permiso de administrar todos los archivos no permite acceder a todos los datos privados de otras aplicaciones. Android sigue restringiendo determinadas ubicaciones, como Android/data y Android/obb. La app omite esas carpetas al recorrer el almacenamiento y no sigue enlaces simbolicos.

La primera version omite por defecto ejecutables, bibliotecas, archivos comprimidos, imagenes, audio, video, fuentes, bases de datos y documentos contenedores. La lista esta definida en el motor de analisis; todavia no se edita desde la interfaz.

Para modificar contenido, el archivo debe ser texto UTF-8 valido. No se modifica un archivo que parezca binario o que no pueda decodificarse como UTF-8. Los nombres pueden reemplazarse aunque el archivo sea binario. No hay deshacer automatico en esta version, por lo que conviene revisar la vista previa y conservar una copia de los archivos importantes antes de aplicar operaciones masivas.

## Compilacion

Se puede compilar desde Android Studio o mediante el workflow Android Debug APK en GitHub Actions. El artefacto se publica como APK debug.

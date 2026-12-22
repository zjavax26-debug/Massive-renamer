# Massive Renamer

Aplicacion Android ligera para buscar y reemplazar texto en nombres de archivos, nombres de carpetas y contenido de archivos dentro de un directorio.

## Objetivos iniciales

- Acceso amplio al almacenamiento compartido mediante el permiso especial de Android para administrar todos los archivos.
- Explorador integrado para elegir la carpeta raíz y analizar sus subcarpetas.
- Vista previa antes de aplicar los cambios.
- Reemplazo literal y sensible a mayusculas/minusculas.
- Deteccion conservadora de contenido binario y lista configurable de extensiones excluidas.
- Cambios de contenido mediante archivo temporal para reducir el riesgo de dejar archivos incompletos.
- APK debug generado por GitHub Actions.

## Seguridad

El permiso de administrar todos los archivos no permite acceder a todos los datos privados de otras aplicaciones. Android sigue restringiendo determinadas ubicaciones, como Android/data y Android/obb. La app no sigue enlaces simbolicos y no modifica archivos que no pueda interpretar como texto UTF-8 valido.

La primera version excluye por defecto ejecutables, bibliotecas, archivos comprimidos, imagenes, audio, video, fuentes, bases de datos y documentos contenedores. La vista previa permite revisar el alcance antes de ejecutar el reemplazo.

## Compilacion

Se puede compilar desde Android Studio o mediante el workflow Android Debug APK en GitHub Actions. El artefacto se publica como APK debug.

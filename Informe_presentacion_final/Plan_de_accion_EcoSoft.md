# Plan de acción de EcoSoft

## Punto de partida

El backlog y el documento de diseño de LimpiaYa definen las historias de usuario del prototipo. EcoSoft implementa esos flujos en Android y una API REST con PostgreSQL y PostGIS. La API calcula la prioridad de cada reporte.

## Orden de ejecución

| Orden | Sprints y criterios | Resultado esperado | Prueba de aceptación |
| --- | --- | --- | --- |
| 1 | S1 · HU01–HU04 | Registro con fecha para validar edad, consentimiento, recuperación y perfil. Acceso por correo y Google, con navegación por rol. | Registrar una cuenta de prueba, rechazar una edad insuficiente, iniciar sesión, abrir el perfil, restaurar la sesión y probar la recuperación con correo de prueba. |
| 2 | S2 y S3 · HU05–HU13 | Captura, sugerencia, GPS, edición, cola persistente y prioridad 40/30/30. | Crear un reporte con y sin conexión, verificar datos en el detalle y comprobar umbrales, cercanía y recurrencia. |
| 3 | S4 · HU14–HU17 | Mapa neutro, leyenda por prioridad, filtros y seguimiento. Ejemplos identificados y separados de los reportes reales. | Filtrar por prioridad, fecha, estado y zona. Abrir un reporte, inspeccionar foto y datos, y comprobar el historial del titular. |
| 4 | S5 · HU21–HU22 | Ayuda contextual para confirmar reportes y explicar una prioridad con los datos del caso. | Abrir el asistente desde ambos flujos, conservar la conversación mientras se usa la pantalla y comprobar respuestas sobre datos ausentes, preguntas ajenas y conectividad. |
| 5 | S6 · HU18–HU20 y HU23–HU24 | Gestión por rol, auditoría de cambios, avisos, catálogo de zonas y API documentada. | Iniciar como personal de la entidad, cambiar un estado, verificar el historial y el aviso. Comprobar el permiso de modificación de zonas con una cuenta autorizada. |
| 6 | S7 · HU27–HU30 | Saldo y progreso, catálogo, límite por producto, historial y canje controlados por el servidor. | Validar un reporte una sola vez, comprobar el saldo y los límites, confirmar y gestionar un canje de prueba. |
| 7 | Validación de la versión | APK actualizado, pruebas automatizadas, prueba visible de Android y evidencia por sprint. | Registrar el resultado de cada flujo y señalar las funciones que todavía dependan del despliegue o de una configuración externa. |

La fecha de nacimiento se solicita para validar el mínimo del backlog. La API la comprueba durante el registro y descarta el valor después de validarlo. El PDF recomienda minimizar este dato.

## Evidencia para el informe y el PPT

- Registrar para cada historia su pantalla, servicio, prueba y resultado. Los estados del archivo original son antecedentes del prototipo.
- Guardar la evidencia técnica en el repositorio y capturar únicamente con cuentas, ubicaciones y reportes de prueba.
- Anotar los pasos de configuración de Google, correo, notificaciones y despliegue. Sin acceso a esos servicios, documentar el estado de su verificación.

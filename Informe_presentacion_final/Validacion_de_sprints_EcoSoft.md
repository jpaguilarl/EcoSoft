# Validación de EcoSoft por sprint

El backlog de LimpiaYa contiene 28 historias. Esta matriz conserva sus identificadores y señala dónde probar cada una en EcoSoft. El [plan de acción](Plan_de_accion_EcoSoft.md) recoge el orden de implementación.

| Sprint | Historia | Implementación y prueba de aceptación |
| --- | --- | --- |
| 1 | HU01 | Bienvenida y registro por correo. Registrar a un usuario de prueba con nombre, apellido, fecha, confirmación y consentimiento. Comprobar las reglas de contraseña en líneas separadas, el rechazo por edad y el saldo inicial en cero. |
| 1 | HU02 | Inicio de sesión y restauración de sesión por rol. Acceder con el correo registrado y abrir de nuevo la app. Para Google se necesitan los clientes OAuth de Android y web del mismo proyecto. |
| 1 | HU03 | Recuperación con código de un uso y vigencia de 20 minutos. Comprobar el correo y confirmar que el código anterior queda invalidado después del cambio. La entrega requiere Resend y remitente verificado. |
| 1 | HU04 | Perfil con identidad, reportes enviados y resueltos, progreso de ecopuntos, privacidad, avisos y cierre de sesión. Comprobar identidad y conteos con dos cuentas de prueba. |
| 2 | HU05 | Cámara con indicación de encuadre e iluminación. Abrirla, dar permiso y capturar una imagen. |
| 2 | HU06 | ML Kit local con tiempo de espera de 3 s y corrección manual. Medir latencia y calidad de sugerencias en un teléfono de gama media con fotografías variadas. |
| 2 | HU07 | GPS con intento automático, coordenadas y pin manual. Simular GPS impreciso, mover el pin y enviar con esa ubicación. |
| 2 | HU08 | Confirmación con foto, tipo de residuo, severidad sugerida y editable, coordenadas y observaciones. Comprobar que persisten después del envío. |
| 2 | HU09 | Borradores persistentes y reintentos con Room y WorkManager. Capturar sin conexión, abrir Pendientes y recuperar la red. Comprobar que se crea un solo reporte. |
| 3 | HU10 | La API calcula la prioridad con severidad declarada (40 %). Comparar los resultados esperados en la prueba de pesos y umbrales. |
| 3 | HU11 | Cercanía a zonas sensibles (30 %). Crear una zona de prueba y comprobar el cambio de puntaje de un reporte cercano después del recálculo. |
| 3 | HU12 | Recurrencia (30 %) con radio de 50 m y ventana de 30 días. Comprobar el puntaje con reportes cercanos y la disminución al resolver uno. |
| 3 | HU13 | Clasificación en baja, media y alta y detalle de la decisión. Contrastar el puntaje de la ficha con el mapa y la bandeja municipal. |
| 4 | HU14 | Mapa neutro en ambos temas, colores por prioridad, agrupación, ubicación y acceso a captura. Cuando la consulta queda vacía, presenta nueve puntos de demostración identificados en Lima. |
| 4 | HU15 | Filtros por prioridad, estado, periodo y zona. Aplicar dos filtros, revisar resultados y restablecerlos. |
| 4 | HU16 | Historial propio y filtro de estado. Iniciar sesión con dos ciudadanos y comprobar aislamiento entre cuentas. |
| 4 | HU17 | Detalle con ampliación de foto, tipo, severidad, puntaje, ubicación y línea de tiempo. La ficha visible a terceros identifica el origen como reporte ciudadano sin publicar la identidad. |
| 5 | HU21 | Asistente de la ficha con prioridad, severidad, zona y recurrencia del caso. Comparar las respuestas con la ficha. |
| 5 | HU22 | Asistente de captura con conversación en pantalla y sugerencias sobre tipo, severidad, foto y ubicación. La clasificación por texto usa el catálogo del dispositivo y la persona confirma la categoría. |
| 6 | HU18 | Entrada por rol y bandeja municipal con filtros. Acceder como ciudadano y personal municipal, y comprobar permisos diferentes. |
| 6 | HU19 | Cambios auditados de estado con validación de la transición y del estado previo. Recorrer Pendiente, En atención y Resuelto desde la bandeja. |
| 6 | HU20 | Avisos en la bandeja de la app, vínculo al reporte y preferencia de avisos del dispositivo. La entrega push en un teléfono requiere FCM configurado. |
| 6 | HU23 | API REST, contratos OpenAPI, PostGIS, almacenamiento de objetos y migraciones. Verificar `/readyz`, `/openapi.json` y el flujo completo en un entorno de prueba. |
| 6 | HU24 | Gestión de zonas reservada a administración. Comparar permisos de creación, edición y desactivación. La entidad conserva la consulta. |
| 7 | HU27 | Validación municipal de reportes elegibles con abono único. Comprobar 10 puntos y repetir la misma validación. |
| 7 | HU28 | Saldo, créditos y desbloqueo del catálogo a partir de 200 puntos. Abrir el perfil antes y después de superar el mínimo. |
| 7 | HU29 | Catálogo de comida y entretenimiento, coste, saldo restante y límite de dos canjes por producto. El entorno de desarrollo incluye dos productos de muestra. El catálogo real requiere productos e imágenes aprobados. |
| 7 | HU30 | Solicitud idempotente, historial de canjes y aprobación, rechazo o entrega por la entidad. Verificar descuento, devolución por rechazo y registro de entrega. |

## Decisiones para documentar en el informe

- La fecha de nacimiento solo se usa para validar la edad declarada en el registro por correo. El acceso con Google utiliza la identidad autorizada por el proveedor. El responsable del tratamiento del despliegue debe confirmar el contacto y la política de privacidad con los datos de su entidad. [Reglamento de la Ley 29733](https://www.sat.gob.pe/TransparenciaV3/Portals/0/Docs/NormasOtrasEntidades/DecretoSupremo016-2024-JUS_ReglamentoLey29733_LeyProteccionDatosPersonales.pdf#page=18)
- La separación municipal por color sigue la NTP 900.058:2019. Las categorías de reporte y las sugerencias de severidad son decisiones operativas de EcoSoft. [Ficha de la norma en INACAL](https://servicios.inacal.gob.pe/cidalerta/biblioteca-detalle.aspx?id=28586) · [Código de colores del MINAM](https://www.minam.gob.pe/gestion-de-residuos-solidos/norma-tecnica-peruana-de-colores-ntp-900-058-2019/)
- Los ejemplos de Lima no generan notificaciones, reportes ni recompensas. La verificación que concede puntos queda a cargo del personal municipal.
- Registra el paquete Android y la huella SHA-1 del APK del equipo en su proyecto de Google Cloud. Crea un cliente web en el mismo proyecto y configura su ID en GOOGLE_WEB_CLIENT_ID. Verifica que el acceso con una cuenta de prueba abra Inicio.
- Para recuperación se requieren `RESEND_API_KEY` y `PASSWORD_RESET_FROM`. Para avisos del dispositivo se requiere la configuración de Firebase y la cuenta de servicio correspondiente. Mantener las claves del servidor fuera del APK.
- El asistente de la beta funciona en el dispositivo con el catálogo. EcoSoft admite personas desde los 14 años. La API de Gemini exige que las aplicaciones que la integran estén dirigidas a mayores de 18 años. [Condiciones de la API de Gemini](https://aistudio.google.com/docs/terms#age-requirements)
- El backlog no incluye una historia para calcular rutas de recojo por calles. El informe EcoSoft-Grupo3 menciona la planificación de mejores rutas como beneficio del mapa y la priorización. La entrega conserva la bandeja de reportes priorizados y la consulta de la ubicación de cada reporte.

## Recorrido de prueba en el emulador

1. Arrancar PostgreSQL/PostGIS y MinIO con `docker compose up -d` desde la raíz del repositorio. Usar los parámetros de desarrollo descritos en [README](../README.md) y [backend/.env.example](../backend/.env.example).
2. Ejecutar `npm run db:migrate` y, para cargar datos de muestra, `npm run db:seed`. Arrancar la API en el puerto `3017` con `PUBLIC_BASE_URL=http://10.0.2.2:3017`. Comprobar `http://127.0.0.1:3017/readyz` en Windows.
3. Configurar el reenvío del puerto de MinIO con `adb reverse tcp:9000 tcp:9000` si el host de la URL firmada es `127.0.0.1`. Instalar el APK para emulador o compilar en Android Studio con `BASE_URL_DEBUG=http://10.0.2.2:3017/v1` en `android/local.properties`. En un emulador Android 17 recién instalado, conceder acceso a la red local con `adb shell pm grant com.ecosoft.app android.permission.ACCESS_LOCAL_NETWORK`. [Permiso de red local en Android 17](https://developer.android.com/privacy-and-security/local-network-permission)
4. Crear una cuenta, cerrar y volver a entrar. Abrir el mapa, comparar los temas, crear un reporte con foto y mover el pin. Confirmar que el reporte aparece en Mis reportes.
5. Iniciar con la cuenta municipal de muestra descrita en el README. Pasar el reporte a En atención y validarlo. Volver a la cuenta ciudadana y verificar el aviso en la app y los 10 ecopuntos. Repetir la validación y comprobar que el saldo sigue igual.

## Evidencia obtenida

- API local con PostgreSQL/PostGIS y MinIO en estado operativo. Pasaron 232 pruebas, incluidas 18 de integración real con la base de datos y el almacenamiento de fotos. El contrato OpenAPI responde correctamente.
- El APK de depuración se compiló y se verificó su firma. Pasaron las 135 pruebas de Android, incluidos los contrastes de texto y etiquetas de estado en ambos temas.
- Una prueba local por API registró una cuenta de prueba, inició sesión, subió una foto, reenvió un reporte sin duplicarlo y verificó 20 reportes. Comprobó el saldo de 200 puntos, un canje idempotente, su aprobación y entrega, y avisos en la bandeja de la aplicación.
- La API local aceptó un código de recuperación de prueba una sola vez, revocó el token de renovación previo y aceptó la nueva contraseña. El envío de correo requiere un remitente configurado.
- En el emulador se abrió el formulario en modo oscuro y se comprobaron las tres reglas de contraseña en filas independientes. Se inició sesión con una cuenta de prueba y se comprobó que el encabezado, los colores de la leyenda y los filtros del mapa estuvieran visibles.
- Con el APK final se inició sesión en Android 17 con una cuenta creada únicamente en la API local. El flujo abrió la cámara, detectó la ubicación, conservó el pin corregido y mostró la guía de severidad. El envío terminó en “¡Reporte recibido!” y la consulta del historial en la API local confirmó la categoría, el estado y las coordenadas corregidas.
- Para publicar, aplicar las migraciones y ejecutar `npm run db:recompute` de forma controlada para recalcular los reportes activos con los pesos nuevos. Configurar OAuth, Resend y FCM, y probarlos con cuentas de prueba.

## Revisión del mapa y de Bonificaciones

- El mapa ciudadano reúne los reportes reales y tres puntos de demostración de Lima bajo los mismos controles de prioridad, estado y fecha. Los puntos de demostración se dibujan en el dispositivo y no forman parte de la bandeja operativa de la municipalidad. Elegir **Todas** quita el filtro de prioridad.
- La leyenda usa chips redondos, un borde para la selección activa y texto junto a cada color. **Más filtros** usa el mismo estilo para combinar prioridad, estado, fecha y zona.
- **Mis bonificaciones** muestra el saldo y su progreso en una tarjeta principal. El catálogo muestra las recompensas publicadas, **Mis canjes** sigue las solicitudes, y **Acreditados** muestra los reportes que ya sumaron ecopuntos.
- La API permite a una sesión municipal acceder a su bandeja y canjes. Una sesión ciudadana recibe HTTP 403 al solicitar esos recursos. El responsable del despliegue provisiona las cuentas municipales.
- **Inicio municipal** vuelve a consultar la bandeja al regresar del detalle y conserva los filtros. **Iniciar atención** guarda el cambio con un toque. **Finalizar reporte** solicita una nota sobre el resultado o la incidencia encontrada. El detalle muestra los puntos aportados por factor y fija el mapa dentro de la tarjeta de ubicación.
- La bandeja abre con reportes activos de los últimos 90 días. **Todos** incluye también los resueltos en el período elegido. **Todo el historial** amplía el intervalo a todas las fechas. La API ordena por puntaje descendente y usa la fecha del reporte para desempatar.
- **Perfil → Apariencia** permite elegir Sistema, Claro u Oscuro. La selección se guarda en el dispositivo. Eliminar la cuenta requiere abrir **Gestión de cuenta** y escribir **ELIMINAR** para confirmar.
- El detalle municipal consulta la validación de ecopuntos al abrir el reporte y muestra **Ecopuntos acreditados** cuando corresponde. Al finalizar, el personal puede elegir un motivo predefinido o escribirlo en **Otro motivo**.

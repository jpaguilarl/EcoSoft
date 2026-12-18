import { Router } from 'express';
import type { PriorityConfig } from '../priority/priority.config.js';

const CSS = `body{margin:0;background:#f5f9f5;color:#25332a;font:1rem/1.6 system-ui,sans-serif}
header,main,footer{max-width:48rem;margin:auto;padding:1.2rem}
header{display:flex;flex-wrap:wrap;justify-content:space-between;align-items:center;gap:.8rem}
header a{color:#0b6623} nav{display:flex;gap:1.25rem;flex-wrap:wrap}
.brand{font-weight:800;font-size:1.65rem;text-decoration:none}a{color:#0b6623}
article{border:1px solid #dce7de;border-radius:1.25rem;padding:clamp(1.2rem,4vw,2.4rem);background:#fff}
h1,h2{line-height:1.2}h1{font-size:clamp(2rem,5vw,3rem);margin:0}h2{margin-top:1.7em}
dl{display:grid;grid-template-columns:minmax(8rem,1fr) 2fr;gap:.65rem;margin-bottom:1rem}
dt{font-weight:700}dd{margin:0}footer{color:#64746a}
@media (prefers-color-scheme:dark){body{background:#151b17;color:#e9f2e8}article{background:#1d2720;border-color:#3c5140}
a,header a{color:#b2e187}footer{color:#aebfae}}
@media(max-width:480px){dl{display:block}dd{margin-bottom:1rem}}
`;

function page(title: string, content: string): string {
  return `<!doctype html><html lang="es"><head><meta charset="utf-8">
  <meta name="viewport" content="width=device-width,initial-scale=1">
  <title>${title} | EcoSoft</title><link rel="stylesheet" href="/ecosoft.css"></head>
  <body><header><a class="brand" href="/">EcoSoft</a><nav aria-label="Navegación">
  <a href="/como-funciona">Cómo funciona</a><a href="/privacidad">Privacidad</a><a href="/terminos">Normas de uso</a>
  </nav></header><main><article><h1>${title}</h1>${content}</article></main>
  <footer>EcoSoft · Reportes ciudadanos y atención municipal</footer></body></html>`;
}

export function createPublicInfoRouter(config: PriorityConfig): Router {
  const router = Router();
  const percent = (weight: number) => Math.round(weight * 10000) / 100;
  const weights = config.weights;
  router.get('/ecosoft.css', (_req, res) => res.type('css').send(CSS));
  router.get(['/', '/como-funciona'], (_req, res) =>
    res.type('html').send(
      page(
        'Cómo funciona EcoSoft',
        `<p>Reporta acumulaciones de residuos en espacios públicos con una foto y marca
    un punto o los extremos de un tramo. Puedes preparar un borrador sin conexión y
    enviarlo después de iniciar sesión.</p>
    <h2>Prioridad de atención</h2>
    <p>El servidor combina cuatro factores para ordenar los reportes. La clasificación de los
    materiales toma como referencia <a href="https://busquedas.elperuano.pe/api/visor_html/1466666-4">el
    Decreto Legislativo N.º 1278</a>. Los pesos son parámetros operativos de EcoSoft.</p>
    <dl><dt>Tipo de residuo · ${percent(weights.type)} %</dt><dd>Riesgo del material confirmado en el catálogo.</dd>
    <dt>Cercanía · ${percent(weights.proximity)} %</dt><dd>Distancia del punto o tramo al borde de una zona
    sensible hasta ${config.zoneInfluenceM} m. El aporte baja con la distancia.</dd>
    <dt>Recurrencia · ${percent(weights.frequency)} %</dt><dd>Reportes adicionales de los últimos
    ${config.windowDays} días, a ${config.radiusM} m o menos. Incluye los resueltos.</dd>
    <dt>Valoración ciudadana · ${percent(weights.severity)} %</dt><dd>La gravedad observada por quien reporta.</dd></dl>
    <p>Prioridad alta desde ${config.altaMin}. Media desde ${config.mediaMin} y por debajo
    de ${config.altaMin}. Baja por debajo de ${config.mediaMin}.${
      config.hazardFloor === 'media'
        ? ' Con esta configuración, la categoría peligrosa tiene como mínimo prioridad media.'
        : ''
    }</p>
    <h2>Zonas sensibles y alertas</h2>
    <p>El cálculo considera colegios, hospitales y otros centros de salud, cuerpos de agua y
    zonas registradas por personal municipal. Los límites de distrito son referenciales. La
    cobertura depende de la cartografía disponible. Los lugares cartografiados provienen de
    <a href="https://www.openstreetmap.org/copyright">OpenStreetMap, ODbL</a>.</p>
    <p>Los reportes peligrosos generan un aviso para las cuentas municipales responsables del área.
    El aviso se puede abrir desde la bandeja de EcoSoft. La entrega fuera de la app depende de la
    configuración de Firebase y del permiso del teléfono.</p>
    <h2>Reciclaje y ecopuntos</h2>
    <p>Activa Reciclaje en el mapa o busca lugares compatibles desde un reporte de material
    aprovechable. Consulta los materiales admitidos y el horario de cada lugar. El inicio ciudadano
    muestra el saldo disponible y cuántos reportes se enviaron, se resolvieron o fueron validados.</p>`,
      ),
    ),
  );
  router.get('/terminos', (_req, res) =>
    res.type('html').send(
      page(
        'Normas de uso',
        `<h2>Reportes ciudadanos</h2>
    <p>Registra acumulaciones reales de residuos en espacios públicos. Revisa el mapa para evitar
    duplicados y confirma el material y el lugar. Marca los extremos si la acumulación ocupa un tramo.
    Evita incluir rostros, identificaciones y otros datos personales en la foto o en las observaciones.</p>
    <h2>Atención municipal</h2>
    <p>La prioridad orienta la revisión municipal. Puedes seguir los cambios en Mis reportes. Si
    observas un residuo peligroso, mantén distancia y repórtalo sin manipularlo.</p>
    <h2>Reciclaje y ecopuntos</h2>
    <p>Consulta qué materiales recibe cada estación. El saldo se acredita cuando el personal
    municipal valida un reporte para ecopuntos. Los canjes dependen del saldo y de la disponibilidad.</p>`,
      ),
    ),
  );
  router.get('/privacidad', (_req, res) =>
    res.type('html').send(
      page(
        'Política de privacidad',
        `<h2>Qué información se usa</h2>
    <p>EcoSoft utiliza nombre y correo para gestionar la cuenta. Durante el registro por correo,
    la fecha de nacimiento permite verificar la edad y se excluye del perfil. Cuando eliges Google,
    la API verifica el inicio de sesión y recibe el perfil básico para asociar tu cuenta.</p>
    <h2>Fotos, ubicación y borradores</h2>
    <p>Al enviar un reporte se guardan la fotografía elegida, el punto o el tramo marcado, el
    material, tu valoración y tus observaciones. Puedes dar permiso al GPS o marcar el lugar en el mapa.
    Los borradores conservan sus datos en el teléfono hasta que los envías o los descartas.
    Evita fotografiar a personas, documentos u otros datos que no sean necesarios para el reporte.</p>
    <h2>Uso y visibilidad</h2>
    <p>La API utiliza estos datos para recibir el reporte, calcular su prioridad, comunicar los
    estados y gestionar ecopuntos. Las cuentas con sesión pueden consultar la ubicación y la foto
    que muestra el mapa. El propietario y el personal municipal autorizado pueden consultar más
    detalles e historial. El mapa no muestra el nombre ni el correo de la cuenta que reportó.</p>
    <h2>Infraestructura y notificaciones</h2>
    <p>EcoSoft aloja su API y datos en Render. Las referencias del mapa provienen de OpenStreetMap.
    El etiquetado de fotos sirve como orientación para elegir una categoría. La bandeja interna
    registra avisos de seguimiento y alertas municipales. Si la entrega al teléfono está habilitada,
    Firebase Cloud Messaging utiliza un identificador del dispositivo.</p>
    <h2>Cuenta y derechos</h2>
    <p>En Perfil puedes mirar tus datos, corregir tu nombre y eliminar la cuenta. Este último
    proceso desactiva el acceso y sustituye los datos de identificación de la cuenta. Los reportes
    pueden conservarse como evidencia de atención. Para conocer tus derechos de acceso,
    rectificación, cancelación y oposición, consulta la
    <a href="https://www.gob.pe/institucion/anpd/normas-legales/6554453-n-016-2024-jus">normativa de
    protección de datos de la ANPD</a>.</p>`,
      ),
    ),
  );
  return router;
}

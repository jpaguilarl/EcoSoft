-- Keep existing ids: saved drafts, report history and recycling acceptance refer to them.
INSERT INTO categories (id, slug, name, description, examples, stream, icon_key,
                        default_severity, type_weight, handling_note, sort_order)
OVERRIDING SYSTEM VALUE
VALUES
  (13, 'pilas-baterias', 'Pilas y baterías', 'Pilas gastadas y baterías pequeñas desechadas.', ARRAY['Pilas AA o AAA', 'Pilas de botón', 'Baterías pequeñas'], 'peligroso', 'warning', 3, 100, 'Evita manipular el material. Reporta la ubicación para que se evalúe su retiro.', 13),
  (14, 'quimicos', 'Químicos y envases contaminados', 'Productos químicos o recipientes con restos identificables.', ARRAY['Pinturas', 'Disolventes', 'Envases de plaguicidas'], 'peligroso', 'warning', 3, 100, 'Mantén distancia y registra el lugar sin abrir los recipientes.', 14),
  (15, 'cortopunzantes', 'Agujas y objetos punzantes', 'Objetos cortantes o punzantes que podrían estar contaminados.', ARRAY['Jeringas', 'Agujas', 'Lancetas'], 'peligroso', 'warning', 3, 100, 'Registra el lugar a distancia. Evita tocar o recoger los objetos.', 15),
  (16, 'poda', 'Poda y restos de jardín', 'Material vegetal separado de los demás residuos.', ARRAY['Ramas', 'Hojas', 'Césped'], 'organico', 'compost', 2, 45, 'Consulta las condiciones del servicio local para residuos de jardinería.', 16),
  (17, 'textiles', 'Textiles y calzado', 'Prendas y calzado descartados en espacios públicos.', ARRAY['Ropa', 'Zapatos', 'Telas'], 'aprovechable', 'dry_cleaning', 1, 30, 'Si el material es tuyo y está limpio, consulta alternativas de reutilización.', 17),
  (18, 'neumaticos', 'Llantas y neumáticos', 'Neumáticos desechados de vehículos o bicicletas.', ARRAY['Llantas de auto', 'Llantas de moto', 'Llantas de bicicleta'], 'especial', 'chair', 3, 70, 'Reporta la ubicación y, si se aprecia, la cantidad de llantas.', 18),
  (19, 'tecnopor', 'Tecnopor y envases sucios', 'Envases con restos de alimentos o materiales difíciles de recuperar.', ARRAY['Bandejas de tecnopor', 'Envases con grasa', 'Vasos desechables sucios'], 'no_aprovechable', 'delete_sweep', 2, 40, 'Separa los envases limpios que acepte el programa de tu localidad.', 19);

ALTER TABLE categories ALTER COLUMN id RESTART WITH 20;

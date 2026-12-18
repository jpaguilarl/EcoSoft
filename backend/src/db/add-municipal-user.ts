import { z } from 'zod';
import { closePool, getPool } from './pool.js';
import { hashPassword } from '../modules/auth/password.js';

async function main(): Promise<void> {
  const [district, email, name] = process.argv.slice(2);
  const password = process.env.ECOSOFT_NEW_MUNICIPAL_PASSWORD ?? '';
  if (
    district === undefined ||
    !/^\d{6}$/.test(district) ||
    !z.email().safeParse(email).success ||
    !name?.trim() ||
    password.length < 12
  ) {
    throw new Error(
      'Uso: npm run db:add-municipal -- <ubigeo> <correo> <nombre>. Indica la contraseña ' +
        'de al menos 12 caracteres en ECOSOFT_NEW_MUNICIPAL_PASSWORD.',
    );
  }
  const result = await getPool().query(
    'INSERT INTO users (email,password_hash,display_name,role,municipal_district_code) ' +
      "SELECT $2,$3,$4,'municipal',code FROM municipal_districts WHERE code = $1 " +
      'ON CONFLICT (email) DO NOTHING',
    [district, email?.trim().toLowerCase(), await hashPassword(password), name.trim()],
  );
  if (result.rowCount !== 1)
    throw new Error('El distrito no está disponible o el correo ya existe.');
  console.log('Se creó una cuenta municipal para el distrito seleccionado.');
}

main()
  .catch((error: unknown) => {
    console.error(error instanceof Error ? error.message : String(error));
    process.exitCode = 1;
  })
  .finally(closePool);

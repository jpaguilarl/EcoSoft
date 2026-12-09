CREATE TABLE reward_verifications (
  report_id uuid PRIMARY KEY REFERENCES reports (id),
  user_id uuid NOT NULL REFERENCES users (id),
  verified_by uuid NOT NULL REFERENCES users (id),
  awarded_at timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX reward_verifications_user_idx ON reward_verifications (user_id);

CREATE TABLE reward_products (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  name text NOT NULL,
  category text NOT NULL CHECK (category IN ('comida', 'entretenimiento')),
  cost integer NOT NULL CHECK (cost > 0),
  stock integer NOT NULL CHECK (stock >= 0),
  active boolean NOT NULL DEFAULT true
);

CREATE TABLE reward_redemptions (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  request_id uuid NOT NULL,
  user_id uuid NOT NULL REFERENCES users (id),
  product_id uuid NOT NULL REFERENCES reward_products (id),
  cost integer NOT NULL CHECK (cost > 0),
  status text NOT NULL DEFAULT 'solicitado'
    CHECK (status IN ('solicitado', 'aprobado', 'entregado', 'rechazado')),
  reviewed_by uuid REFERENCES users (id),
  created_at timestamptz NOT NULL DEFAULT now(),
  UNIQUE (user_id, request_id)
);
CREATE INDEX reward_redemptions_user_product_idx ON reward_redemptions (user_id, product_id);

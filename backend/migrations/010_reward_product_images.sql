ALTER TABLE reward_products ADD COLUMN image_url text
  CHECK (image_url IS NULL OR image_url LIKE 'https://%');

CREATE TABLE report_media (
  key text PRIMARY KEY,
  content_type text NOT NULL,
  body bytea,
  etag text,
  upload_token_hash bytea UNIQUE,
  upload_expires_at timestamptz,
  modified_at timestamptz NOT NULL DEFAULT now(),
  CHECK (body IS NULL OR octet_length(body) BETWEEN 1 AND 8388608)
);

CREATE INDEX report_media_pending_expiry ON report_media (upload_expires_at)
  WHERE upload_expires_at IS NOT NULL;

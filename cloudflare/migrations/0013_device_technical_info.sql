ALTER TABLE devices
ADD COLUMN technical_info_json TEXT NOT NULL DEFAULT '{}';

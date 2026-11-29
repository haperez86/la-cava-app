-- HU-33 (CA5): el número de aprobación del datáfono admite hasta 40 caracteres.
ALTER TABLE bill ALTER COLUMN approval_code TYPE varchar(40);

-- Attachments go up in parts (attachment.initiate-upload / complete-upload):
-- the file's name, how many parts it comes in and the size it declared.
ALTER TABLE assets
    ADD COLUMN file_name     text,
    ADD COLUMN num_parts     int NOT NULL DEFAULT 1,
    ADD COLUMN declared_size bigint;

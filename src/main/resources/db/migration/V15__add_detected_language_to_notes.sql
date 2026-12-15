-- Dominant language detected during transcription (BCP-47 tag such as
-- "en" or "en-US"). Null for notes completed before language detection.
ALTER TABLE notes ADD COLUMN detected_language TEXT;

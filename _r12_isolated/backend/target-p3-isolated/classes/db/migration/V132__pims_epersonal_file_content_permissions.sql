-- Content permissions are intentionally unassigned. A security administrator must
-- explicitly attach them to a scoped role after the document classification matrix is approved.
INSERT INTO permissions (code, description) VALUES
 ('PERSONAL_FILE_VIEW', 'View governed e-Personal File document metadata and content in assigned scope'),
 ('PERSONAL_FILE_UPLOAD', 'Upload governed e-Personal File documents in assigned scope')
ON CONFLICT (code) DO NOTHING;

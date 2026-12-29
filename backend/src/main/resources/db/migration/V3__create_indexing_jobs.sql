-- A deployed schema may have recorded V1 before the durable worker table was
-- added there. Keep this forward migration so those databases can start too.
CREATE TABLE IF NOT EXISTS indexing_jobs (
    id UUID PRIMARY KEY,
    repository_id UUID NOT NULL,
    user_id UUID NOT NULL,
    status VARCHAR(20) NOT NULL,
    worker_id UUID,
    lease_until TIMESTAMP WITH TIME ZONE,
    error_message TEXT,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_indexing_jobs_status_created
    ON indexing_jobs (status, created_at);
CREATE INDEX IF NOT EXISTS idx_indexing_jobs_status_lease
    ON indexing_jobs (status, lease_until);

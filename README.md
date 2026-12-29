# RepoChat

Chat with your GitHub repositories. RepoChat indexes source code, retrieves
relevant code chunks for each question, and streams answers with links back to
the source files.

![RepoChat indexing and chat workflow](docs/images/repochat-workflow.svg)

## What it does

- Sign in with GitHub and connect public or private repositories.
- Index repository source files into PostgreSQL with `pgvector`.
- Ask questions in a streaming chat grounded in indexed code.
- Follow citations to the matching files and line ranges on GitHub.
- Use Ollama locally, or configure OpenRouter-compatible chat and Cloudflare
  Workers AI embeddings.

## Architecture

![RepoChat system architecture](docs/images/repochat-architecture.svg)

The local Docker Compose setup also includes Nginx as the entry point, Ollama
for local chat and embeddings, and PostgreSQL with the `vector` extension.

## Tech stack

| Area | Technologies |
| --- | --- |
| Web client | Next.js, React, TypeScript |
| API | Java 25, Spring Boot, Spring AI |
| Database and vector search | PostgreSQL, pgvector |
| Authentication | GitHub OAuth |
| Local AI | Ollama |
| Optional hosted AI | OpenRouter-compatible chat API, Cloudflare Workers AI embeddings |

## Run locally with Docker Compose

### Prerequisites

- Docker with Docker Compose
- A GitHub OAuth App for sign-in

1. Copy the example environment file:

   ```powershell
   Copy-Item .env.example .env
   ```

2. In `.env`, set `GITHUB_CLIENT_ID` and `GITHUB_CLIENT_SECRET`. Set
   `TOKEN_ENCRYPTOR_PASSWORD` and `TOKEN_ENCRYPTOR_SALT` to independent,
   randomly generated values. For local OAuth, configure the GitHub OAuth App
   callback URL as `http://localhost/login/oauth2/code/github`.
3. Start the application:

   ```sh
   docker compose up -d --build
   ```

4. Open [http://localhost](http://localhost).

The first start downloads the configured Ollama models and may take a while.
To stop the services, run `docker compose down`. To also remove local database
and Ollama data, run `docker compose down -v`.

## AI provider configuration

The Compose defaults use Ollama for chat and embeddings. To use hosted
providers, update `.env`:

- **OpenRouter-compatible chat:** set `CHAT_PROVIDER=openai` and provide
  `OPENROUTER_API_KEY`. `OPENROUTER_BASE_URL` and `OPENROUTER_CHAT_MODEL` can
  also be changed.
- **Cloudflare embeddings:** set `EMBEDDING_PROVIDER=cloudflare` and provide
  `CLOUDFLARE_ACCOUNT_ID` and `CLOUDFLARE_API_TOKEN`. The default embedding
  model returns 768 dimensions, matching the vector-store configuration.

Restart or rebuild the affected service after changing environment settings.
When hosted providers are enabled, prompts or repository code chunks may be
sent to those providers for inference. Use local Ollama if repository content
must remain on your infrastructure.

## Configuration

See [`.env.example`](.env.example) for the full local configuration template
and [DEPLOYMENT.md](DEPLOYMENT.md) for the Render and Neon deployment guide.
For an explanation of the architecture, dependencies, and key functions, see
the [RepoChat Engineering Guidebook](docs/RepoChat-Guidebook.pdf). Its
[editable HTML source](docs/RepoChat-Guidebook.html) is maintained alongside
the PDF.
Do not commit `.env` files or production credentials.

Database changes use Flyway migrations, and Hibernate validates the schema at
startup. The local readiness endpoint is
`http://localhost/actuator/health/readiness`; it checks the database and the
configured chat and embedding provider settings. Nginx reports unhealthy when
this endpoint fails.

Indexing jobs are stored in PostgreSQL and processed by a separate
`indexing-worker` service in Docker Compose. Worker replicas can be scaled
independently; enable processing only on worker instances with
`INDEXING_WORKER_ENABLED=true`. Chat history loads 50 messages at a time, with
older pages fetched on demand. Automatic deletion is opt-in: set
`CHAT_HISTORY_RETENTION_DAYS` to a positive number of days; zero (the default)
preserves all history. GitHub connect/read timeouts default to 5/20 seconds and
can be set with `GITHUB_CONNECT_TIMEOUT_SECONDS` and
`GITHUB_READ_TIMEOUT_SECONDS`.

Authenticated users can inspect `/actuator/metrics`. Queue metrics include
`repochat.indexing.jobs` (tagged by status) and
`repochat.indexing.queue.oldest.seconds`; streamed provider latency is recorded
as `repochat.ai.chat.request` with provider and outcome tags.

Database changes are applied with Flyway migrations; Hibernate validates the
schema at startup instead of changing it automatically. The API readiness
endpoint is `/actuator/health/readiness`; it checks database connectivity and
that the configured chat and embedding providers have the required settings.

## Project layout

```text
backend/       Spring Boot API, GitHub integration, indexing and RAG
client/        Next.js web application
docker/        PostgreSQL initialization and Nginx configuration
deploy/        Optional local AI service configuration
docs/images/   README architecture and workflow diagrams
```

## License

No license file is currently included in this repository. Contact the
repository owner for reuse or distribution terms.

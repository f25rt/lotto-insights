# Lotto Insights

A dashboard for storing PCSO lotto results and reviewing historical statistics by lotto game. Frequency and ranking views describe past draws; they cannot predict an independent fair draw or improve the odds of winning.

## Run locally with Docker Compose

1. Run `docker compose up --build` from this folder.
2. Open http://localhost:5173.
3. Download the local summary model once with `docker compose exec ollama ollama pull llama3.2`.

The API runs on port 8080, PostgreSQL stores the draw archive, and Ollama provides local AI summaries. On a fresh database, use the manual entry or fetch control to populate results. The importer uses the PCSO page configured in Settings: https://www.pcso.gov.ph/searchlottoresult.aspx.

## Deploy to Render with Supabase

This repository includes a root `Dockerfile` that builds the React dashboard into the Spring Boot application, plus `render.yaml` for a single Render web service. The hosted app listens on Render's `PORT` and serves both the dashboard and `/api` from one service.

1. Create a Supabase project and open **Connect** in its dashboard. Copy the **Session pooler** connection details for an IPv4 hosted service.
2. In Render, create a Blueprint from this repository and set `SPRING_DATASOURCE_URL`, `SPRING_DATASOURCE_USERNAME`, `SPRING_DATASOURCE_PASSWORD`, `APP_DB_ADMIN_TOKEN`, and `APP_DB_CREDENTIALS_KEY` as secret environment variables. Use long, different random values for the admin and encryption keys. Use the exact pooler host and username Supabase provides. For JDBC, use `jdbc:postgresql://<pooler-host>:5432/postgres?sslmode=require`.
3. Deploy. The Spring application creates/updates tables on startup. In the Lotto Insights Settings page, the Database connection card shows the configured provider, host, database, and live connection status.
4. If using a hosted AI summary service, add its key in the AI settings after deployment. Ollama is not included in the Render service; local Compose remains the out-of-box Ollama setup.

In Settings, choose Supabase or Local PostgreSQL, enter the JDBC URL and username, then enter the password and deployment admin key to test and switch the live connection. Passwords are masked in the form and encrypted at rest with `APP_DB_CREDENTIALS_KEY`; the admin key is checked on the server and is not saved in the browser. Leave the password blank to keep the current password. The selected database configuration is retained in the bootstrap database so it can be restored when the app restarts. Local Docker Compose defaults to the `db` service; change the example admin and encryption keys before exposing a local instance.

## Stack

- React, TypeScript, Vite, Material UI
- Java 21, Spring Boot, Spring Web, Spring AI OpenAI-compatible chat, Jsoup
- PostgreSQL (local Docker or hosted Supabase), Docker

AI is used only to summarize computed historical statistics. It does not browse for results: the importer reads the configured results page and stores matching draws. Historical rankings are not predictive probabilities.

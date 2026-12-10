# Lotto Insights

A dashboard for storing PCSO lotto results and reviewing historical statistics by lotto game. Frequency and ranking views describe past draws; they cannot predict an independent fair draw or improve the odds of winning.

## Run locally with Docker Compose

1. Run `docker compose up --build` from this folder.
2. Open http://localhost:5173.
3. Download the local summary model once with `docker compose exec ollama ollama pull llama3.2`.

The API runs on port 8080, PostgreSQL stores the draw archive, and Ollama provides local AI summaries. Manual and scheduled imports use PCSO's official search page, then the PCSO-hosted LottoMatik results page if the search page blocks the app server. The importer covers the five six-number games: 6/58, 6/55, 6/49, 6/45, and 6/42.

## Deploy to Render with Supabase

This repository includes a root `Dockerfile` that builds the React dashboard into the Spring Boot application, plus `render.yaml` for a single Render web service. The hosted app listens on Render's `PORT` and serves both the dashboard and `/api` from one service.

1. Create a Supabase project and open **Connect** in its dashboard. Copy the **Session pooler** connection details for an IPv4 hosted service.
2. In Render, create a Blueprint from this repository and set `SPRING_DATASOURCE_URL`, `SPRING_DATASOURCE_USERNAME`, `SPRING_DATASOURCE_PASSWORD`, `APP_DB_ADMIN_TOKEN`, and `APP_DB_CREDENTIALS_KEY` as secret environment variables. Use long, different random values for the admin and encryption keys. Use the exact pooler host and username Supabase provides. For JDBC, use `jdbc:postgresql://<pooler-host>:5432/postgres?sslmode=require`.
3. Deploy. The Spring application creates or updates tables on startup. In Lotto Insights Settings, the Database connection card shows the active provider, host, database, and connection status.

Database settings can also be changed live in Lotto Insights Settings. Choose Supabase or Local PostgreSQL, enter the JDBC URL and username, then enter the password and admin key to test and switch the connection without restarting the app. Passwords are masked in the form and encrypted at rest with `APP_DB_CREDENTIALS_KEY`; the admin key is checked on the server and is not saved in the browser. Leave the password blank to keep the current password. The selected connection is restored after application restarts. Local Compose uses the `db` service; change the example admin and encryption keys before exposing a local instance.

## Host Llama on Render (optional)

Llama can run on Render as a separate private service. Deploy `render-ollama.yaml` as a second Blueprint. It builds from `ollama.Dockerfile`, attaches a persistent disk for the model, and downloads `llama3.2` at first start. This requires a paid Render service with enough memory; the Blueprint selects the 4 GB Pro compute plan and a 10 GB disk. The model is about 2 GB. Once the service is live, copy its internal address from Render's **Connect** panel and set the Lotto Insights AI provider to Ollama, model `llama3.2`, and base URL `http://<internal-host>:11434/v1`. Keep the Ollama service private to your Render network.

If you don't want a separate Ollama service, configure a hosted OpenAI-compatible AI provider in the AI settings instead.

## Stack

- React, TypeScript, Vite, Material UI
- Java 21, Spring Boot, Spring Web, Spring AI OpenAI-compatible chat, Jsoup
- PostgreSQL (local Docker or hosted Supabase), Docker

AI is used only to summarize computed historical statistics. It does not browse for results: the importer reads PCSO result pages and stores matching six-number draws. Historical rankings are not predictive probabilities.

FROM ollama/ollama:latest
COPY ollama-entrypoint.sh /usr/local/bin/lotto-ollama-entrypoint
RUN chmod 755 /usr/local/bin/lotto-ollama-entrypoint
ENV OLLAMA_HOST=0.0.0.0:11434
EXPOSE 11434
ENTRYPOINT ["/usr/local/bin/lotto-ollama-entrypoint"]

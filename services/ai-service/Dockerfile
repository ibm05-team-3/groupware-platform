FROM python:3.14.10-slim
ENV TZ=Asia/Seoul
WORKDIR /app
COPY pyproject.toml ./
COPY app ./app
COPY agents ./agents
COPY tools ./tools
COPY knowledge ./knowledge
COPY domains ./domains
RUN pip install --no-cache-dir .
EXPOSE 8100
CMD ["uvicorn", "app.main:app", "--host", "0.0.0.0", "--port", "8100", "--loop", "app.db:loop_factory"]

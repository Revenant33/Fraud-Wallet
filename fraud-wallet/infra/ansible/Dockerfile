# Ansible does not run on Windows, so we run it from this small container.
FROM python:3.12-slim
RUN apt-get update && apt-get install -y --no-install-recommends openssh-client \
    && rm -rf /var/lib/apt/lists/*
RUN pip install --no-cache-dir "ansible>=12,<13"

# ADR 0001: Microservices on Docker Compose, without Eureka or Config Server

- Status: accepted
- Date: 2026-11-13

## Context

The project must demonstrate Spring Boot microservices patterns (saga, outbox,
resilience, security) as a solo developer in 6 to 8 weeks. Classic Spring Cloud
stacks add a discovery server (Eureka) and a configuration server (Config Server).

## Decision

Services are deployed with Docker Compose and find each other by **Compose DNS
names** (`http://account-service:8080`). Configuration comes from **environment
variables** per service. Eureka and Config Server are not used.

## Consequences

- Positive: far less infrastructure to build, run and debug; weeks saved for
  security, events and the AI part.
- Positive: the same approach carries over to Kubernetes, which also provides DNS
  discovery and config through ConfigMaps and Secrets.
- Negative: no dynamic registry or live config refresh. Acceptable at this scale.
- Both tools are listed as future work in the project brief.

# Atalhos de desenvolvimento. `make` mostra a lista.

# Senha só do banco local (compose.yaml). Em produção a variável vem do ambiente.
export DB_PASSWORD ?= kubo_nfse_dev

SOURCES := src test build.clj

.DEFAULT_GOAL := help

##@ Ambiente
.PHONY: up down psql migrate
up: ## Sobe o PostgreSQL local
	docker compose up -d --wait
down: ## Para o PostgreSQL local, mantendo os dados
	docker compose down
psql: ## Abre o banco local no psql
	docker compose exec postgres psql -U kubo_nfse
migrate: ## Aplica as migrações pendentes
	clojure -M:run migrate

##@ Execução
.PHONY: api worker
api: ## Roda a API (HTTP_PORT, padrão 8080)
	clojure -M:run api
worker: ## Roda o worker
	clojure -M:run worker

##@ Clientes da API
.PHONY: client client-rotate client-disable
client: ## Cria um cliente e mostra a chave: make client NAME="Kubo"
	@: $(if $(NAME),,$(error Informe NAME, ex.: make client NAME="Kubo"))
	@clojure -M:run create-client "$(NAME)"
client-rotate: ## Troca a chave de um cliente: make client-rotate ID=...
	@: $(if $(ID),,$(error Informe ID))
	@clojure -M:run rotate-client-key "$(ID)"
client-disable: ## Bloqueia um cliente: make client-disable ID=...
	@: $(if $(ID),,$(error Informe ID))
	@clojure -M:run disable-client "$(ID)"

##@ Qualidade
.PHONY: check test test-unit test-integration lint fmt fmt-check
check: lint fmt-check test ## Lint, formatação e testes (mais rápido com make -j4 check)
test: test-unit test-integration ## Roda todos os testes
test-unit: ## Roda os testes sem banco
	clojure -M:test:unit
test-integration: ## Roda os testes com PostgreSQL (precisa de make up)
	clojure -M:test:integration
lint: ## Analisa o código com clj-kondo
	clojure -M:lint
fmt: ## Formata o código
	clojure -M:fmt fix $(SOURCES)
fmt-check: ## Confere a formatação sem alterar
	clojure -M:fmt check $(SOURCES)

##@ Entrega
.PHONY: build
build: ## Gera target/kubo_nfse.jar
	clojure -T:build uber

.PHONY: help
help:
	@awk 'BEGIN {FS = ":.*## "} \
	  /^##@/ {printf "\n%s\n", substr($$0, 5)} \
	  /^[a-z-]+:.*## / {printf "  \033[36m%-18s\033[0m %s\n", $$1, $$2}' $(MAKEFILE_LIST)

# Atalhos de desenvolvimento. `make` mostra a lista.

# Env files (criados por `make env`). Cada processo recebe só o que é dele: a chave mestra dos
# certificados fica em .env.worker e nunca chega à API. Os testes não leem env files.
WITH_ENV    := bin/with-env .env --
WITH_API    := bin/with-env .env .env.api --
WITH_WORKER := bin/with-env .env .env.worker --

SOURCES := src test build.clj

.DEFAULT_GOAL := help

##@ Ambiente
.PHONY: env up down psql migrate
env: ## Cria .env, .env.api e .env.worker, com chaves novas; nunca sobrescreve
	@test -e .env || { install -m 600 .env.example .env && echo "Criado .env"; }
	@if [ -e .env.api ] && [ -e .env.worker ]; then echo "As chaves já existem: nada a fazer"; \
	else clojure -M:run generate-keys .; fi
up: ## Sobe o PostgreSQL local
	docker compose up -d --wait
down: ## Para o PostgreSQL local, mantendo os dados
	docker compose down
psql: ## Abre o banco local no psql
	docker compose exec postgres psql -U kubo_nfse
migrate: ## Aplica as migrações pendentes
	$(WITH_ENV) clojure -M:run migrate

##@ Execução
.PHONY: api worker
api: ## Roda a API (HTTP_PORT, padrão 8080)
	$(WITH_API) clojure -M:run api
worker: ## Roda o worker
	$(WITH_WORKER) clojure -M:run worker

##@ Clientes da API
.PHONY: client client.rotate client.disable
client: ## Cria um cliente e mostra a chave: make client NAME="Kubo"
	@: $(if $(NAME),,$(error Informe NAME, ex.: make client NAME="Kubo"))
	@$(WITH_ENV) clojure -M:run create-client "$(NAME)"
client.rotate: ## Troca a chave de um cliente: make client.rotate ID=...
	@: $(if $(ID),,$(error Informe ID))
	@$(WITH_ENV) clojure -M:run rotate-client-key "$(ID)"
client.disable: ## Bloqueia um cliente: make client.disable ID=...
	@: $(if $(ID),,$(error Informe ID))
	@$(WITH_ENV) clojure -M:run disable-client "$(ID)"

##@ Contribuintes
.PHONY: certificate
certificate: ## Envia o certificado A1: make certificate TAXPAYER=... PFX=arquivo.pfx
	@: $(if $(and $(TAXPAYER),$(PFX)),,$(error Informe TAXPAYER e PFX, ex.: make certificate TAXPAYER=... PFX=~/empresa.pfx))
	@$(WITH_ENV) bin/send-certificate "$(TAXPAYER)" "$(PFX)"

##@ Qualidade
.PHONY: check test test.unit test.integration lint fmt fmt.check
check: lint fmt.check test ## Lint, formatação e testes (mais rápido com make -j4 check)
test: test.unit test.integration ## Roda todos os testes
test.unit: ## Roda os testes sem banco
	clojure -M:test:unit
test.integration: ## Roda os testes com PostgreSQL (precisa de make up)
	clojure -M:test:integration
lint: ## Analisa o código com clj-kondo
	clojure -M:lint
fmt: ## Formata o código
	clojure -M:fmt fix $(SOURCES)
fmt.check: ## Confere a formatação sem alterar
	clojure -M:fmt check $(SOURCES)

##@ Entrega
.PHONY: build
build: ## Gera target/kubo_nfse.jar
	clojure -T:build uber

.PHONY: help
help:
	@awk 'BEGIN {FS = ":.*## "} \
	  /^##@/ {printf "\n%s\n", substr($$0, 5)} \
	  /^[a-z.]+:.*## / {printf "  \033[36m%-18s\033[0m %s\n", $$1, $$2}' $(MAKEFILE_LIST)

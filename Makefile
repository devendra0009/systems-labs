# Systems Lab — common commands
# Examples:
#   make up
#   make app MODULE=01
#   make bench MODULE=01 TEST=ramp
#   make down

MODULE ?= 01
TEST ?= ramp
ROOT := $(dir $(abspath $(lastword $(MAKEFILE_LIST))))
INFRA := $(ROOT)infra
V1 := $(ROOT)modules/01-flash-sale/v1
LOAD := $(ROOT)loadtests/01-flash-sale
BASE_URL ?= http://localhost:8088

.PHONY: up down app app-local logs bench reset-stock help

help:
	@echo "make up              - Postgres + Prometheus + Grafana + cAdvisor"
	@echo "make app             - Build & run flashsale v1 in Docker (profile app)"
	@echo "make app-local       - Run Spring Boot on host (needs Java 21 + make up)"
	@echo "make bench TEST=ramp - Run k6 script (baseline|ramp|spike|soak|chaos)"
	@echo "make reset-stock     - POST reset stock=100"
	@echo "make down            - Stop infra (+ app profile)"

up:
	docker compose -f "$(INFRA)/docker-compose.yml" up -d postgres prometheus grafana cadvisor

app:
	docker compose -f "$(INFRA)/docker-compose.yml" --profile app up -d --build flashsale-app

app-local:
	cd "$(V1)" && mvn -q spring-boot:run

down:
	docker compose -f "$(INFRA)/docker-compose.yml" --profile app down

logs:
	docker compose -f "$(INFRA)/docker-compose.yml" --profile app logs -f --tail=100

bench:
	k6 run -e BASE_URL=$(BASE_URL) "$(LOAD)/$(TEST).js"

reset-stock:
	curl -s -X POST "$(BASE_URL)/api/v1/products/sku-hot-1/reset" \
	  -H "Content-Type: application/json" \
	  -d "{\"stock\":100}"
	@echo

(ns kubo-nfse.modules.documentation.routes
  "Documentação da API: a especificação OpenAPI e a página que a mostra (Scalar). São públicas: não
  contêm dados."
  (:require
   [clojure.java.io :as io]))

(def ^:private content-security-policy
  "A página recebe chaves de API nos testes de requisição: nada carrega nem envia dados para fora
  deste serviço."
  (str "default-src 'none'; script-src 'self'; connect-src 'self'; img-src 'self' data: blob:; "
       "font-src 'self' data:; style-src 'self' 'unsafe-inline'; worker-src 'self' blob:; "
       "base-uri 'none'; form-action 'none'; frame-ancestors 'none'"))

(defn- resource [path content-type cache-control]
  (fn [_request]
    {:status  200
     :headers {"Content-Type"            content-type
               "Cache-Control"           cache-control
               "Content-Security-Policy" content-security-policy
               "Referrer-Policy"         "no-referrer"
               "X-Content-Type-Options"  "nosniff"}
     :body    (io/input-stream (io/resource path))}))

(defn routes []
  [["/openapi.json" {:get (resource "docs/openapi.json" "application/json; charset=utf-8" "no-cache")}]
   ["/docs" {:get (resource "docs/index.html" "text/html; charset=utf-8" "no-cache")}]
   ;; A versão no caminho permite cache longo.
   ["/docs/scalar-1.89.0.js" {:get (resource "docs/scalar-1.89.0.js" "text/javascript; charset=utf-8"
                                             "public, max-age=31536000, immutable")}]])

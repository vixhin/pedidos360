# Pedidos360 — Plataforma Cloud Native de E-Commerce, Logística, Streaming y Analítica

Plataforma integral de comercio electrónico y logística de última milla en tiempo real con arquitectura de microservicios sobre **Spring Boot / Java 21**, frontend moderno en **Angular 21**, autenticación híbrida (**Microsoft Entra ID / Azure AD** y **JWT local en base de datos**), protección anti-bot con **Cloudflare Turnstile**, mensajería transaccional asíncrona con **RabbitMQ (DLX/DLQ y administración dinámica de topología)**, procesamiento de eventos en streaming con **Apache Kafka (KRaft / ZooKeeper con Outbox Pattern y Dead Letter Topic)**, persistencia aislada en **PostgreSQL 16** con versionamiento **Flyway**, proxy inverso seguro con **Caddy (HTTPS automático)** e infraestructura como código con **Terraform en AWS**.

---

## Contexto, Problema y Objetivos

**Contexto.** Pedidos360 es una plataforma de comercio electrónico con despacho de última milla. Participan cuatro perfiles: cliente, vendedor, repartidor y administrador.

**Problema.** Un monolito mezcla catálogo, stock, pedidos y despacho. Un fallo en una parte detiene todo, no se puede escalar por separado y no hay trazabilidad de lo que ocurre con cada pedido. Además, la autenticación y los permisos por rol quedan repartidos y sin control central.

**Objetivos medibles y cómo se comprueban**

| # | Objetivo | Indicador | Resultado |
| :-: | :--- | :--- | :--- |
| 1 | Separar el dominio en servicios independientes con datos aislados | 8 servicios y 7 bases PostgreSQL, una por servicio | Cumplido (ver *Microservicios y Puertos*) |
| 2 | Que todo acceso desde el navegador pase por un único punto con token válido | Toda llamada a `/api/bff/**` sin token responde 401 | 153 de 153 comprobaciones de extremo a extremo correctas (perfil de producción) |
| 3 | Restringir cada operación por rol y scope | Matriz de permisos por ruta en el BFF (ver *Seguridad*) | Comprobado con las cuentas de cada rol |
| 4 | Desacoplar los servicios con mensajería | Cada evento de pedido llega a los servicios interesados y los fallos terminan en una cola de errores | Comprobado en RabbitMQ y Kafka (ver *Mensajería*) |
| 5 | Despliegue reproducible con un solo comando | Terraform crea la infraestructura y `scripts/deploy-ec2.sh` despliega | Ensayo de despliegue: 23 comprobaciones correctas, 0 fallidas |
| 6 | Calidad verificable | Pruebas unitarias en los 8 servicios y pruebas de extremo a extremo | 338 pruebas unitarias con 0 fallos; 153/153 y 153/153 de extremo a extremo |

---

## Contenido

1. [Arquitectura General del Sistema](#arquitectura-general-del-sistema)
2. [Arquitectura de Uso y Flujos por Rol](#arquitectura-de-uso-y-flujos-por-rol)
3. [Integración de Mensajería y Streaming (RabbitMQ + Kafka)](#integracion-de-mensajeria-y-streaming-rabbitmq--kafka)
4. [Estructura del Repositorio](#estructura-del-repositorio)
5. [Autenticación Híbrida y Seguridad](#autenticacion-hibrida-y-seguridad)
6. [Microservicios y Puertos](#microservicios-y-puertos)
7. [APIs de Administración (RabbitMQ y Kafka)](#apis-de-administracion-rabbitmq-y-kafka)
8. [Opciones de Ejecución con Docker Compose](#opciones-de-ejecucion-con-docker-compose)
9. [Scripts de Infraestructura y Gestión](#scripts-de-infraestructura-y-gestion)
10. [Variables de Entorno y Manejo Seguro de Secretos](#variables-de-entorno-y-manejo-seguro-de-secretos)
11. [Infraestructura como Código (Terraform) y Despliegue en AWS](#infraestructura-como-codigo-terraform-y-despliegue-en-aws)
12. [Pruebas y Calidad de Código](#pruebas-y-calidad-de-codigo)
13. [Seguridad: Roles, Scopes y Validaciones](#seguridad-roles-scopes-y-validaciones)
14. [Mensajería y Streaming: Colas, Tópicos y Evidencia](#mensajeria-y-streaming-colas-topicos-y-evidencia)
15. [Verificación y Resultados](#verificacion-y-resultados)
16. [Estado de Implementación](#estado-de-implementacion)
17. [Equipo y Entrega](#equipo-y-entrega)
18. [Despliegue con Terraform (paso a paso)](#despliegue-con-terraform-paso-a-paso)

---

## Arquitectura General del Sistema

El sistema implementa el patrón **BFF (Backend for Frontend)** y **API Gateway** con aislamiento estricto de redes internas:

```
                                  USUARIO / CLIENTE
                                          │
                        ┌─────────────────┴─────────────────┐
                        │                                   │
                   (Navegador)                         (Navegador)
               Microsoft Entra ID                  Login Local + Captcha
             (OAuth2 / PKCE Tokens)               (Cloudflare Turnstile)
                        │                                   │
                        └─────────────────┬─────────────────┘
                                          │  HTTPS / WSS
                                          v
                                    CADDY PROXY
                         (TLS Automático / Reverse Proxy)
                                          │
                    ┌─────────────────────┴─────────────────────┐
                    │                                           │
                    v                                           v
         Angular 21 Frontend (SPA)                     BFF / API Gateway :8090
       (Portal Cliente, Vendedor,                     (Validador Resource Server
        Repartidor, Analítica, Staff)                  de Entra ID, Filtros RBAC)
                                                                │
     ┌──────────────────┬─────────────────┬─────────────────────┼─────────────────────┬──────────────────┐
     │                  │                 │                     │                     │                  │
     v                  v                 v                     v                     v                  v
usuario :8081     pedidos :8082     carrito :8083        productos :8085        analitica :8084     notificacion :8086
 (RBAC, Sesiones,  (Outbox Pattern,  (Expiración,          (Stock, Reservas,     (Kafka Consumer,    (Push/Inbox,
  Admin Rabbit)     Motor Precios)   Idempotencia)         Catálogo)             Admin Kafka)        Plantillas)
     │                  │                 │                     │                     │                  │
     │            chat :8091              │                     │                     │                  │
     │            (WebSocket/STOMP)       │                     │                     │                  │
     │                  │                 │                     │                     │                  │
     └──────────────────┴────────┬────────┴─────────────────────┴─────────────────────┴──────────────────┘
                                 │
                 ┌───────────────┴───────────────┐
                 │                               │
                 v                               v
          PostgreSQL 16                  RABBITMQ CLUSTER (AMQP)
     (7 Bases de Datos Aisladas           (Eventos Operacionales,
       con Migraciones Flyway)             ACK/NACK manual, DLX/DLQ)
                                                 │
                                 ┌───────────────┴───────────────┐
                                 v                               v
                       APACHE KAFKA CLUSTER              KAFKA UI :8089
                     (KRaft / ZooKeeper Brokers,     (Gestión Visual Web
                      Event Streaming, Outbox DLT)    de Brokers y Tópicos)
```

---

## Arquitectura de Uso y Flujos por Rol

Pedidos360 organiza sus funcionalidades según roles y casos de negocio:

```
┌─────────────────┐       ┌─────────────────┐       ┌─────────────────┐       ┌─────────────────┐
│     CLIENTE     │       │    VENDEDOR     │       │   REPARTIDOR    │       │  ADMINISTRADOR  │
├─────────────────┤       ├─────────────────┤       ├─────────────────┤       ├─────────────────┤
│• Catálogo/Stock │       │• Gestión Stock  │       │• Pedidos Libres │       │• Panel Métricas │
│• Carrito activo │       │• Reservas Stock │       │• Autoasignación │       │• Admin RabbitMQ │
│• Cupones/Reglas │       │• Lista Pedidos  │       │• Estado Entrega │       │• Admin Kafka    │
│• Seguimiento    │       │• Notificaciones │       │• Chat en Vivo   │       │• Gestión Users  │
│• Chat Repartidor│       │• Actualizaciones│       │• Historial Ruta │       │• Bootstrap Prod │
└─────────────────┘       └─────────────────┘       └─────────────────┘       └─────────────────┘
```

### 1. Flujo de Compra y Despacho (Cliente ➔ Vendedor ➔ Repartidor)
1. **Autenticación:** El usuario inicia sesión mediante Microsoft Entra ID o cuenta local en base de datos protegida con **Cloudflare Turnstile**.
2. **Catálogo y Carrito:** El cliente explora productos en `productos-service`. Al agregar artículos, `carrito-service` valida propiedad e interactúa con el stock.
3. **Cotización y Cupones:** `pedidos-service` evalúa reglas comerciales en `MotorComercialService` (tarifas comunales, umbrales de envío gratis y cupones de descuento).
4. **Confirmación con Outbox Pattern:** Al crearse el pedido, se almacena transaccionalmente en PostgreSQL y en la tabla de Outbox. El publicador asíncrono distribuye el evento a:
   * **RabbitMQ:** Para notificar a `carrito-service` (vaciar carrito) y `notificacion-service`.
   * **Apache Kafka (`pedidos360.pedidos.v1`):** Para alimentar analítica en tiempo real y registro histórico de eventos.
5. **Asignación y Entrega:** Los repartidores visualizan pedidos libres en el portal `/repartidor`. Al tomar un pedido, se habilita una sala de **Chat en Tiempo Real** mediante WebSocket/STOMP en `chat-service`.

---

## Integración de Mensajería y Streaming (RabbitMQ + Kafka)

El diseño arquitectónico desacopla deliberadamente los propósitos de mensajería:

| Característica | RabbitMQ (Event-Driven Microservices) | Apache Kafka (Event Streaming & Analytics) |
| :--- | :--- | :--- |
| **Propósito Principal** | Coordinación operativa síncrona/asíncrona entre microservicios de negocio. | Streaming continuo de eventos, auditoría inmutable y analítica en tiempo real. |
| **Garantía de Entrega** | Confirmaciones manuales `basicAck` / `basicNack` con Dead Letter Exchange (`pedidos360.dlx`). | Outbox Pattern transaccional, `acks=all`, productor idempotente y Dead Letter Topic (`pedidos360.pedidos.dlt.v1`). |
| **Retención** | Efímera (el mensaje se elimina al confirmarse el consumo). | Persistente y configurable (retención de 24h para datos y 7 días para DLT con política de limpieza). |
| **Administración** | API REST dinámica en `usuario-service` (`/api/admin/rabbit/**`). | API REST y cliente administrativo en `analitica-service` (`/api/admin/kafka/**`) y CLI scripts. |

---

## Estructura del Repositorio

```
pedidos360/
├── Backend/
│   ├── usuario/                     # Auth, JWT, RBAC, Sessions, Turnstile, RabbitMQ Admin
│   ├── pedidos/                     # Pedidos, Outbox Pattern, Motor Comercial, Cupones
│   ├── productos/                   # Catálogo, Stock, Reservas temporales
│   ├── carrito/                     # Carrito de compra, expiración programada
│   ├── notificacion/                # Notificaciones por usuario, plantillas de evento
│   ├── analitica/                   # Métricas, consumidores Kafka/Rabbit, Kafka Admin API
│   ├── chat/                        # WebSocket / STOMP, conversaciones pedido-repartidor
│   ├── bff/                         # Backend for Frontend, Resource Server Entra ID
│   ├── docker-compose.yml           # Stack estándar para desarrollo local
│   ├── docker-compose.kafka.yml     # Overlay Kafka KRaft + Kafka UI
│   ├── docker-compose.kafka-zookeeper.yml # Clúster Kafka con ZooKeeper y 2 brokers
│   ├── docker-compose.rabbitmq-cluster.yml # Clúster RabbitMQ 3 nodos alta disponibilidad
│   ├── docker-compose.ec2.yml       # Overlay para producción EC2 con Caddy HTTPS
│   ├── Caddyfile                    # Configuración de proxy inverso y TLS automático
│   ├── init-dbs.sql                 # Inicialización de bases de datos PostgreSQL
│   └── .env.example                 # Plantilla de variables de entorno para desarrollo
├── pedidos360-frontend/             # SPA en Angular 21 (vistas de cliente, staff, admin, courier)
├── terraform/                       # Módulos Terraform (network, security_group, ec2, api_gateway)
├── scripts/
│   ├── kafka-admin.sh / .ps1        # Scripts de administración e inspección de tópicos y grupos Kafka
│   ├── backup-postgres.sh           # Respaldo automatizado con compresión gzip
│   ├── restore-postgres.sh          # Restauración controlada de base de datos
│   └── deploy-ec2.sh / .ps1         # Despliegue automatizado idempotente por SSH
└── docs/                            # Documentación de arquitectura, costos AWS y runbooks
```

---

## Autenticación Híbrida y Seguridad

Pedidos360 cuenta con dos vías seguras de autenticación:

1. **Microsoft Entra ID (Azure AD):**
   * El frontend utiliza `@azure/msal-browser` y `@azure/msal-angular` para autenticar usuarios mediante Authorization Code Flow con PKCE.
   * Las peticiones se dirigen a `/api/bff/**`. El BFF valida el token JWT contra los endpoints públicos JWKS de Microsoft, verificando firma, `issuer`, `audience` y scopes antes de comunicarse con los microservicios internos.
2. **Autenticación Local (Base de Datos + JWT):**
   * Endpoint de autenticación propio en `usuario-service` con contraseñas encriptadas mediante BCrypt (cost factor 12).
   * Validado en frontend y backend mediante **Cloudflare Turnstile** para mitigar ataques de fuerza bruta y bots.
   * Emisión de Access Token JWT (HMAC-SHA256 con secreto de longitud criptográfica) y Refresh Tokens rotativos con persistencia de sesiones en tabla `user_sessions`.

---

## Microservicios y Puertos

| Servicio | Puerto Local | Responsabilidad | Base de Datos |
| :--- | :---: | :--- | :--- |
| **Caddy** | `80, 443` | Reverse proxy HTTPS y terminación TLS automática (en despliegue EC2). | — |
| **Frontend** | `4200` | Aplicación Angular 21 (servida vía `npm start` en local o Nginx en contenedor). | — |
| **bff** | `8090` | OAuth2 Resource Server para Entra ID y Gateway para el frontend. | — |
| **usuario** | `8081` | Gestión de usuarios, perfiles, sesiones, Turnstile y Admin RabbitMQ. | `usuario_db` |
| **pedidos** | `8082` | Gestión de pedidos, motor comercial, Outbox Publisher a Kafka y RabbitMQ. | `pedidos_db` |
| **carrito** | `8083` | Carrito de compras y control de expiración. | `carrito_db` |
| **productos** | `8085` | Catálogo, inventario y reservas de stock. | `productos_db` |
| **analitica** | `8084` | Procesamiento analítico de streaming, métricas y Admin API de Kafka. | `analitica_db` |
| **notificacion**| `8086` | Notificaciones en tiempo real derivadas de eventos. | `notificacion_db` |
| **chat** | `8091` | WebSocket / STOMP (`/ws-chat`) para comunicación cliente-repartidor. | `chat_db` |
| **PostgreSQL 16**| `5432` | Motor de base de datos relacional para los microservicios. | Multi-DB |
| **RabbitMQ** | `5672 / 15672`| Broker de mensajería AMQP y consola web de gestión. | — |
| **Apache Kafka**| `9092 / 9094`| Broker de streaming de eventos distribuido. | — |
| **Kafka UI** | `8089` | Interfaz gráfica web para administración de Kafka. | — |

---

## APIs de Administración (RabbitMQ y Kafka)

### 1. Administración de RabbitMQ (`/api/admin/rabbit/**`)
Disponible en `usuario-service` y ruteado a través del BFF (`/api/bff/admin/rabbit/**`):
* `GET /queues`, `POST /queues`, `PUT /queues/{id}`, `DELETE /queues/{id}`: Gestión dinámica de colas y parámetros DLX.
* `GET /exchanges`, `POST /exchanges`, `PUT /exchanges/{id}`, `DELETE /exchanges/{id}`: Gestión de exchanges.
* `GET /bindings`, `POST /bindings`, `DELETE /bindings/{id}`: Enrutamiento dinámico de mensajes.
* `POST /sync`: Sincronización forzada en caliente entre base de datos y broker RabbitMQ.
* *Protección de Recursos:* Los elementos nucleares poseen la marca `protected_resource = true` impidiendo su eliminación accidental (HTTP 409 Conflict).

### 2. Administración de Kafka (`/api/admin/kafka/**`)
Disponible en `analitica-service` y ruteado a través del BFF (`/api/bff/admin/kafka/**`):
* `GET /topics`: Listar todos los tópicos del clúster con sus particiones, réplicas y configuraciones activas.
* `GET /topics/{name}`: Detalle e inspección de un tópico específico.
* `POST /topics`: Creación dinámica de tópicos con particiones, factor de replicación, retención (`retention.ms`) y cleanup policy.
* `PUT /topics/{name}`: Modificación de configuraciones o adición de particiones.
* `DELETE /topics/{name}`: Eliminación controlada de tópicos.
* `GET /consumer-groups`: Listar todos los Consumer Groups activos en el clúster.
* `GET /consumer-groups/{groupId}`: Inspección del estado, miembros asignados y coordinador del grupo.

---

## Opciones de Ejecución con Docker Compose

El repositorio provee entornos reproducibles para diferentes escenarios:

### Opción 1: Desarrollo Local Estándar (Base + Kafka KRaft + Kafka UI)
Inicia los 8 microservicios, PostgreSQL, RabbitMQ, Apache Kafka en modo KRaft y Kafka UI:
```bash
cd Backend
docker compose -f docker-compose.yml -f docker-compose.kafka.yml up -d --build
```
* **Frontend Angular:**
  ```bash
  cd pedidos360-frontend
  npm install
  npm start
  ```
  Acceso en `http://localhost:4200`.
* **Consolas Administrativas:**
  * Kafka UI: `http://localhost:8089`
  * RabbitMQ Management: `http://localhost:15672`
  * pgAdmin (opcional): `http://localhost:5050`

### Opción 2: Clúster de RabbitMQ (3 Nodos en Alta Disponibilidad)
Para evaluar resiliencia y clustering de RabbitMQ:
```bash
docker compose -f Backend/docker-compose.rabbitmq-cluster.yml up -d
```
Verificar estado del clúster:
```bash
docker exec -it pedidos360-rabbit1 rabbitmqctl cluster_status
```

### Opción 3: Clúster de Kafka con ZooKeeper y Múltiples Brokers
Para evaluar topología tradicional de streaming con ZooKeeper y 2 brokers Kafka:
```bash
docker compose -f Backend/docker-compose.kafka-zookeeper.yml up -d
```
Consola Kafka UI vinculada al clúster ZooKeeper disponible en `http://localhost:8089`.

---

## Scripts de Infraestructura y Gestión

Ubicados en la carpeta `scripts/`:

### 1. Administración de Kafka vía Terminal
* **Linux / macOS / WSL:** `scripts/kafka-admin.sh`
* **Windows PowerShell:** `scripts/kafka-admin.ps1`

Ejemplos de uso:
```bash
# Listar tópicos
./scripts/kafka-admin.sh list-topics

# Describir un tópico y ver particiones
./scripts/kafka-admin.sh describe-topic pedidos360.pedidos.v1

# Crear un nuevo tópico
./scripts/kafka-admin.sh create-topic mi-nuevo-topico 3 1

# Listar Consumer Groups e inspeccionar lag
./scripts/kafka-admin.sh list-groups
./scripts/kafka-admin.sh describe-group analitica-group
```

### 2. Respaldos y Restauración de Base de Datos
* **Respaldo con compresión gzip y verificación de integridad:**
  ```bash
  ./scripts/backup-postgres.sh
  ```
* **Restauración asistida desde respaldo comprimido:**
  ```bash
  ./scripts/restore-postgres.sh /ruta/al/backup_pedidos360_fecha.sql.gz
  ```

---

## Variables de Entorno y Manejo Seguro de Secretos

El proyecto cuenta con un validador estricto de secretos en el arranque (`StartupSecretsValidator`) que bloquea el inicio en entornos productivos si faltan variables críticas o si se detectan valores por defecto inseguros.

> [!IMPORTANT]
> **NUNCA** suba archivos `.env` reales con claves privadas al control de versiones. El archivo `.gitignore` raíz excluye automáticamente todos los patrones `.env*`.

Para configurar el entorno local, copie la plantilla base:
```bash
cp Backend/.env.example Backend/.env
```

Parámetros clave requeridos:

| Variable | Descripción |
| :--- | :--- |
| `BFF_INTERNAL_KEY` | Clave interna para comunicación S2S entre microservicios (mínimo 32 caracteres). |
| `JWT_SECRET` | Secreto criptográfico HMAC para generación y firma de tokens JWT locales. |
| `ADMIN_BOOTSTRAP_TOKEN` | Token secreto utilizado para el procedimiento de bootstrap inicial del usuario administrador. |
| `AZURE_TENANT_ID` | Identificador de inquilino de Microsoft Entra ID. |
| `AZURE_API_CLIENT_ID`| Identificador de aplicación de la API (BFF) en Entra ID. |
| `TURNSTILE_SITE_KEY` | Clave pública del widget de Cloudflare Turnstile. |
| `TURNSTILE_SECRET_KEY` | Clave secreta para la validación servidor a servidor de Turnstile. |
| `POSTGRES_USER` / `POSTGRES_PASSWORD` | Credenciales de conexión al motor de base de datos PostgreSQL. |
| `RABBITMQ_USER` / `RABBITMQ_PASSWORD` | Credenciales del broker de RabbitMQ. |

---

## Infraestructura como Código (Terraform) y Despliegue en AWS

La infraestructura está automatizada en `terraform/` con módulos desacoplados:
* `network`: VPC con subred pública, Internet Gateway y tablas de ruteo.
* `security_group`: Filtrado de puertos de mínimo privilegio (`80`, `443` y SSH `22` restringido a IP autorizada).
* `ec2`: Instancia Ubuntu 22.04 optimizada (t3.medium o t3.large, EBS gp3 cifrado e IMDSv2 obligatorio).
* `elastic_ip`: Dirección IP pública persistente asociada al dominio sslip.io.
* `api_gateway`: API Gateway HTTP para enrutamiento seguro hacia el BFF.
* `rds`: base PostgreSQL administrada (opcional, se activa con `enable_rds = true`).

> [!NOTE]
> La arquitectura está diseñada específicamente para optimizar costos en **AWS Academy Learner Lab**, evitando servicios administrados de alto costo (EKS, ALB o NAT Gateway) y dejando RDS como opción y manteniendo un gasto mensual estimado inferior al límite de créditos asignados.

---

## Pruebas y Calidad de Código

El repositorio incluye suites exhaustivas de pruebas automatizadas:
* **Pruebas Unitarias y de Integración Backend:** JUnit 5, Mockito y Spring Boot Starter Test en los 8 microservicios con reporte de cobertura generado por JaCoCo.
* **Pruebas E2E de Frontend:** Playwright (`pedidos360-frontend/e2e/`) que valida flujos completos de inicio de sesión, compra, carrito y navegación entre perfiles.
* **Pipeline de Integración Continua (GitHub Actions):** Automatiza la compilación de microservicios, ejecución de pruebas unitarias, validación de sintaxis de Terraform (`terraform fmt -check`), build del frontend y verificación de configuraciones de Docker Compose en cada Pull Request.

Para ejecutar las pruebas en un microservicio:
```bash
cd Backend/<servicio>
./mvnw test          # En Windows PowerShell: .\mvnw test
```

---

## Seguridad: Roles, Scopes y Validaciones

**Cadena de control.** El token de Microsoft Entra ID llega al BFF. El BFF valida firma, emisor, audiencia y expiración con las claves públicas de Microsoft y exige el scope `access_as_user`. Después agrega sus propias cabeceras de identidad y llama al servicio con una clave interna (`X-Internal-Service-Key`). Caddy elimina esas cabeceras de cualquier petición que venga del navegador.

**Matriz de permisos en el BFF**

| Ruta bajo `/api/bff` | Requisito |
| :--- | :--- |
| `GET productos/**`, `carrito/**`, `notificaciones/**`, `pedidos/**` (consulta y creación) | scope `access_as_user` |
| `POST` / `PUT productos/**` | rol VENDEDOR o ADMIN |
| `DELETE productos/**`, `DELETE pedidos/**` | rol ADMIN |
| `PUT pedidos/**` (actualización) | rol ADMIN, VENDEDOR o REPARTIDOR |
| `PUT pedidos/{id}/estado` | scope; el servicio valida qué cambio permite cada rol (el cliente solo cancela el suyo) |
| `pedidos/cupones`, `pedidos/configuracion`, `pedidos/admin/**` | rol ADMIN |
| `usuarios/me` | scope `access_as_user` |
| `usuarios/**` (gestión), `analitica/**`, `admin/rabbit/**`, `admin/kafka/**` | rol ADMIN |
| `chat/**` | CLIENTE, REPARTIDOR, ADMIN o scope |
| Cualquier otra ruta | token válido |

**Otros controles**
* **Rutas internas bloqueadas desde fuera.** Caddy responde 403 a `/actuator/*`, `/api/internal/*`, `/api/<servicio>/internal/*` y `/api/*/admin/outbox/*`, y 404 a `/api/auth/bootstrap-admin`.
* **Chat por WebSocket.** El servicio de chat acepta el JWT local o el token de Microsoft, que valida con `EntraTokenValidator` (firma, emisor, audiencia, expiración y scope).
* **Login local protegido.** BCrypt con costo 12, tokens de refresco rotativos y Cloudflare Turnstile. Turnstile solo protege el login y el registro locales; el inicio de sesión con Microsoft no lo usa. En producción el servicio `usuario` no arranca con la clave de prueba de Cloudflare, por eso el despliegue pide la clave secreta real.
* **Sin administrador automático.** El perfil de desarrollo no crea administradores y en producción el bootstrap está bloqueado.
* **Secretos validados al iniciar.** `StartupSecretsValidator` impide arrancar en producción con valores débiles o por defecto.
* **Pruebas de validación.** Las pruebas de extremo a extremo comprueban 401 sin token, 403 con rol insuficiente, que el BFF no permita escalar privilegios y el bloqueo de rutas internas.

---

## Mensajería y Streaming: Colas, Tópicos y Evidencia

**RabbitMQ** (exchange `pedidos360.events`, tipo topic):

| Cola | Claves de enrutamiento | Consumidor | Cola de errores |
| :--- | :--- | :--- | :--- |
| `cart.queue` | `pedido.creado` | carrito | `cart.dlq` |
| `notifications.queue` | `pedido.#`, `carrito.#`, `usuario.#` | notificación | `notifications.dlq` |
| `analytics.queue` | `#` (todos los eventos) | analítica | `analytics.dlq` |
| `chat.pedido.estado.queue` | `pedido.estado.actualizado` | chat | `chat.dlq` (exchange `chat.dlx`) |

Los consumidores confirman con `basicAck` solo después de procesar. Si fallan, el mensaje va con `basicNack` al exchange `pedidos360.dlx` y queda en la cola de errores para revisarlo.

**Kafka** (modo KRaft): tópico `pedidos360.pedidos.v1` (3 particiones, retención 24 h) y `pedidos360.pedidos.dlt.v1` (retención 7 días). El servicio de pedidos publica con el patrón Outbox: el pedido y el evento se guardan en la misma transacción. Analítica consume con idempotencia. Los mensajes que fallan van al tópico DLT con sus cabeceras de error.

**Cómo ver la evidencia**
* RabbitMQ: `http://localhost:15672` (pestañas *Queues* y *Exchanges*).
* Kafka UI: `http://localhost:8089` (*Topics*, *Messages* y *Consumers*).
* Terminal: `./scripts/kafka-admin.sh list-topics` y `./scripts/kafka-admin.sh list-groups`.

---

## Verificación y Resultados

Estos resultados se obtuvieron levantando el sistema completo con Docker Compose sobre bases de datos nuevas.

| Verificación | Resultado |
| :--- | :--- |
| Pruebas unitarias de los 8 servicios (JUnit 5 y Mockito) | 338 pruebas, 0 fallos |
| Extremo a extremo, perfil de producción (Caddy, RabbitMQ, Kafka, Entra ID simulado) | 153 de 153 correctas |
| Extremo a extremo, perfil de desarrollo | 153 de 153 correctas |
| Ensayo del script de despliegue (claves, redespliegues, Kafka, Flyway en los 7 servicios) | 23 correctas, 0 fallidas |

| Servicio | Pruebas unitarias | Fallos |
| :--- | :-: | :-: |
| usuario | 86 | 0 |
| pedidos | 69 | 0 |
| productos | 27 | 0 |
| carrito | 25 | 0 |
| notificacion | 26 | 0 |
| analitica | 49 | 0 |
| chat | 31 | 0 |
| bff | 25 | 0 |

Las pruebas con Microsoft usan un proveedor de identidad simulado que firma tokens con las mismas reglas de emisor, audiencia y scope. El inicio de sesión real con Microsoft se prueba aparte, en el navegador.

---

## Estado de Implementación

| Capacidad | Estado | Cómo se probó |
| :--- | :-: | :--- |
| Inicio de sesión con Microsoft Entra ID (PKCE) | Hecho | Proveedor de identidad simulado y navegador local |
| Roles, scopes y control por propietario | Hecho | Comprobaciones 401 y 403 de punta a punta |
| Inicio de sesión local con Turnstile | Hecho | Pruebas de login; en producción exige la clave real |
| RabbitMQ con colas de errores (DLQ) | Hecho | Comprobaciones de punta a punta |
| Kafka con outbox, idempotencia y tópico de errores (DLT) | Hecho | Comprobaciones de punta a punta, incluida la caída de Kafka |
| Chat en tiempo real autenticado | Hecho | Comprobaciones de punta a punta |
| Migraciones Flyway en los 7 servicios | Hecho | Base nueva y base existente |
| Despliegue con Terraform y `scripts/deploy-ec2.sh` | Hecho | Ensayo del script real: 23 de 23 comprobaciones |

--- | :-: | :--- |
| Inicio de sesión con Microsoft Entra ID (PKCE) | Sí | Con proveedor de identidad simulado y en el navegador local | Prueba con el tenant real y los tres roles |
| Roles, scopes y control por propietario | Sí | Sí (401 y 403) | — |
| Inicio de sesión local con Turnstile | Sí | Sí (en producción exige la clave real) | — |
| RabbitMQ con colas de errores (DLQ) | Sí | Sí | — |
| Kafka con outbox, idempotencia y tópico de errores (DLT) | Sí | Sí, incluida la caída de Kafka | Clúster de varios brokers |
| Chat en tiempo real autenticado | Sí | Sí | — |
| Migraciones Flyway en los 7 servicios | Sí | Sí (base nueva y base existente) | — |
| Despliegue con Terraform y `scripts/deploy-ec2.sh` | Sí | Ensayo local con comandos simulados | Despliegue en AWS con evidencia |
| Registro de la URL HTTPS como URI de redirección en Azure | Manual | No | Hacerlo tras el despliegue |

---

## Equipo y Entrega

Asignatura DSY1107 Desarrollo Cloud Native I, sección 001D. Docente: Jorge Augusto Niochet.

| Integrante | Contribución |
| :--- | :--- |
| Martin Gauna | BFF, mensajería RabbitMQ y Kafka, motor comercial, interfaz por rol, Terraform, CI y pruebas |
| Valentina Ruiz | Análisis SonarQube, endurecimiento de pedidos, productos, carrito y notificaciones, migraciones Flyway |
| Vicente Maulén | Frontend inicial, identidad, despliegue en EC2, correcciones y verificación final |
| Freddy Muñoz | Cuenta propietaria del tenant de Microsoft Entra ID |

Material de la entrega: este README, `docs/` (runbook de despliegue, reversa, rotación de secretos, análisis estático y costos), el informe técnico y la presentación.

---

## Despliegue con Terraform (paso a paso)

Requisitos: Terraform, AWS CLI, Git Bash, la llave `.pem` y las credenciales del laboratorio.

1. Credenciales de AWS Academy en `~/.aws/credentials`.
2. Infraestructura:
   ```bash
   cd terraform/environments/dev
   terraform init
   terraform plan -out=plan.tfplan
   terraform apply plan.tfplan
   cd ../../..
   ```
3. En Cloudflare, en el widget de Turnstile, agregar el dominio `<ip-con-guiones>.sslip.io` y copiar la **Secret Key**. La IP sale de `terraform -chdir=terraform/environments/dev output -raw public_ip`.
4. Desplegar. El script clona `main`, genera `.env.production`, levanta Docker Compose y comprueba la salud de cada contenedor y de Flyway:
   ```bash
   TURNSTILE_SECRET_KEY='<clave secreta>' ./scripts/deploy-ec2.sh dev <ruta/llave.pem>
   ```
   * Con Kafka: agregar `KAFKA_ENABLED=true` (usar una instancia con más memoria que `t3.medium`).
   * Con RDS: agregar `POSTGRES_PASSWORD='<db_password de terraform.tfvars>'`.
   * En PowerShell: `$env:TURNSTILE_SECRET_KEY='...'; .\scripts\deploy-ec2.ps1 -Environment dev -SshKeyPath <llave.pem>`
   * Las demás claves se generan solas, se guardan en la instancia y se conservan en los redespliegues.
5. En Azure, en el registro de la aplicación SPA, agregar `https://<ip-con-guiones>.sslip.io` como URI de redirección.

El detalle de cada variable está en `terraform/README.md` y `docs/DEPLOYMENT_RUNBOOK.md`.

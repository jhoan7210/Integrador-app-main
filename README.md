# Espera Digital 🍕 — Sistema de Gestión de Espera Digital y Preventa (QR)

Proyecto del **Curso integrador I: sistemas - software**. Sistema Spring Boot
para pizzería que digitaliza la cola de espera y permite hacer el pedido
desde el celular antes de sentarse a la mesa.

## ✅ Qué se corrigió / completó

El repo original tenía una UI bonita pero **no funcional de extremo a extremo**.
Se corrigió y conectó todo el flujo real a base de datos:

| Problema encontrado | Solución |
|---|---|
| `pom.xml` con un bloque `<dependencies>` duplicado/anidado (XML inválido, no compilaba) | Se reescribió limpio, con una sola sección de dependencias |
| `application.properties` con typo (`Rspring.jpa.show-sql`) y password hardcodeado de Postgres | Se separó en perfil **H2 por defecto** (cero configuración) + perfil `postgres` con credenciales por variables de entorno |
| `/cola` mostraba una posición fija (`3`) hardcodeada | Ahora usa la entidad `ColaVirtual` real: posición y tiempo de espera se calculan contando clientes en BD |
| `/mesas` no guardaba la mesa elegida (solo resaltaba con JS) | Ahora hace `POST /mesas/seleccionar`, marca la mesa como ocupada y la guarda en sesión |
| `/personalizar` → `/confirmar` no creaba ningún `Pedido` | Ahora crea `Pedido` + `DetallePedido` + `Ticket` reales en BD, calculando el total con precios de BD |
| `/ticket` mostraba datos de ejemplo fijos (`#089`, `$12.00`...) | Ahora muestra el pedido real recién creado (código de ticket, ítems, extras, total, mesa) |
| `/cocina` era un tablero 100% maqueta sin botones funcionales | Ahora lee pedidos reales agrupados por estado y cada botón hace `POST /cocina/avanzar/{id}` para mover el pedido por el flujo `RECIBIDO → EN_PREPARACION → EN_HORNO → LISTO → ENTREGADO` |
| No existía capa de Servicio (toda la lógica estaba dispersa o ausente) | Se creó `PedidoService` (arquitectura **MVC + DAO**, principio **SRP** de SOLID) que concentra toda la lógica de negocio |
| Faltaban repositorios (`TicketRepository`) y métodos de consulta necesarios | Se agregaron |

## 🚀 Cómo ejecutarlo (sin instalar nada extra)

Requiere solo **Java 17+** y **Maven** (o el wrapper si lo agregas).

```bash
mvn spring-boot:run
```

La app levanta en `http://localhost:8080` usando **H2 en archivo**
(`./data/esperadigital.mv.db`), así que tus pedidos persisten entre
reinicios sin que tengas que instalar PostgreSQL. Consola H2 disponible en
`http://localhost:8080/h2-console` (JDBC URL: `jdbc:h2:file:./data/esperadigital`,
usuario `sa`, sin password).

### Usar PostgreSQL en vez de H2 (para despliegue)

```bash
export DB_URL=jdbc:postgresql://localhost:5432/restaurante
export DB_USERNAME=postgres
export DB_PASSWORD=tu_password
mvn spring-boot:run -Dspring-boot.run.profiles=postgres
```

## 🧭 Flujo de la aplicación

1. **`/`** — Pantalla de bienvenida, simula el escaneo del QR.
2. **`/cola`** — Te registra como cliente anónimo y muestra tu posición real
   en la cola (heurística: 5 min de espera por cada persona delante).
3. **`/mesas`** — Lista las mesas disponibles desde BD; al elegir una se marca
   como ocupada y queda asociada a tu sesión.
4. **`/personalizar`** — Arma tu pizza (tamaño, masa, extras) con precios
   reales desde BD; el total se calcula en vivo con JS.
5. **`/confirmar`** (POST) — Crea el `Pedido`, su `DetallePedido` y el
   `Ticket` en una sola transacción.
6. **`/ticket`** — Muestra el comprobante real del pedido recién creado.
7. **`/cocina`** — Kitchen Display System: tablero en tiempo real (auto-refresh
   cada 15s) con 3 columnas. Cada botón avanza el pedido al siguiente estado.
   Al marcar "Entregado" la mesa se libera automáticamente.
8. **`/admin`** — Dashboard con KPIs reales (clientes, pedidos del día,
   ventas, comparación vs. ayer, gráfico por ubicación, últimos 5 pedidos).

## 🏗️ Arquitectura (Unidad 3 del sílabo: MVC, DAO, SOLID)

```
controller/   → Capa de presentación (HTTP, sesión, vistas Thymeleaf)
service/      → Capa de negocio (PedidoService) — toda la lógica vive aquí
repository/   → Capa DAO (Spring Data JPA)
entity/       → Modelo de dominio (JPA)
templates/    → Vistas (Thymeleaf + Tailwind)
```

- **MVC**: Controller delega en Service, Service usa Repository, la Vista solo
  pinta lo que el Model le entrega.
- **DAO**: cada entidad tiene su `JpaRepository`, sin SQL embebido en
  controllers.
- **SOLID (SRP)**: `PedidoService` concentra la lógica para que el Controller
  no tenga reglas de negocio.

## 📋 Próximos pasos sugeridos (Unidad 4 del sílabo)

- Tests unitarios de `PedidoService` (JUnit + Mockito) — *Pruebas de software*.
- Validación de entrada con `spring-boot-starter-validation` (ya está en el
  `pom.xml`, falta anotar los DTOs/formularios) — *Pruebas de seguridad*.
- Autenticación simple para `/admin` y `/cocina` con Spring Security
  (la entidad `Usuario` ya existe, falta el repositorio y el login).
- Empaquetado con `mvn package` + despliegue en un servidor con Maven,
  monitoreo de logs (Logback ya viene con Spring Boot) y backups
  programados de la base de datos — *Despliegue, Monitoreo y Mantenimiento*.

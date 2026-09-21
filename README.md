# DRIP Store — E-commerce Backend

REST API for **DRIP**, an online fashion store. It handles customer accounts, the product
catalogue, orders, and mobile-money checkout through **M-Pesa STK Push** (Lipa Na M-Pesa
Online). It is built with Spring Boot 3 and serves the
[DRIP storefront](https://github.com/ray100-art/DRIP--ECOMMERCE-FRONTED).

[![Build](https://github.com/ray100-art/DRIP---ECOMMERCE-BACKEND/actions/workflows/build.yml/badge.svg)](https://github.com/ray100-art/DRIP---ECOMMERCE-BACKEND/actions/workflows/build.yml) ![Java](https://img.shields.io/badge/Java-17-orange) ![Spring Boot](https://img.shields.io/badge/Spring_Boot-3.2-6DB33F) ![MySQL](https://img.shields.io/badge/MySQL-8-4479A1)

## Features

- **Authentication.** Register and log in with passwords hashed by BCrypt. Login returns a
  signed JWT, and a request filter validates the token on later calls.
- **Product catalogue.** Full CRUD with brand, category, price, sale price, stock, rating and
  badge. The catalogue is seeded on first start.
- **Orders.** Checkout captures line items, shipping, discount and totals. Admins move an
  order through `pending → processing → shipped → delivered`.
- **M-Pesa payments.** Starts an STK Push to the customer's phone and receives Safaricom's
  payment callback. It accepts `07xx`, `01xx`, `+2547xx` and `2547xx` phone formats.
- **CORS** is configured for the storefront origins.

## Tech stack

| Layer | Tools |
|---|---|
| Language | Java 17 |
| Framework | Spring Boot 3.2 (Web, Security, Data JPA) |
| Auth | Spring Security, BCrypt, JJWT |
| Data | MySQL 8, Hibernate |
| Payments | Safaricom Daraja API (M-Pesa STK Push, sandbox) |
| Build | Maven (wrapper included), Lombok |

## Project structure

```
src/main/java/com/drip/store/
├── config/        Security, JWT filter and utility, CORS, M-Pesa client
├── controller/    Auth, Product, Order, User and M-Pesa REST endpoints
├── data/          Catalogue seeder
├── dto/           STK Push request and response
├── model/         User, Product, Order, OrderItem (JPA entities)
├── repository/    Spring Data repositories
└── service/       M-Pesa STK Push logic
```

## API

| Method | Endpoint | Purpose |
|---|---|---|
| `POST` | `/api/auth/register` | Create an account |
| `POST` | `/api/auth/login` | Log in and receive a JWT |
| `GET` | `/api/products` | List products |
| `GET` | `/api/products/{id}` | Get one product |
| `POST` `PUT` `DELETE` | `/api/products[/{id}]` | Manage the catalogue |
| `POST` | `/api/orders` | Place an order |
| `GET` | `/api/orders[/{id}]` | List orders or get one |
| `PUT` | `/api/orders/{id}/status` | Update order status |
| `DELETE` | `/api/orders/{id}` | Delete an order |
| `GET` | `/api/users` | List users |
| `POST` | `/api/mpesa/stkpush` | Start an M-Pesa payment |
| `POST` | `/api/mpesa/callback` | Safaricom payment callback |

## Running locally

**Requirements:** JDK 17 or newer, and MySQL 8 with an empty `dripstore` database.

1. Set the environment variables listed in [`.env.example`](.env.example). Configuration is
   read from the environment, so no credentials live in the code.
   ```bash
   export DB_PASSWORD=your-mysql-password
   export JWT_SECRET=a-random-string-of-at-least-32-characters
   # Optional, for payments: MPESA_CONSUMER_KEY, MPESA_CONSUMER_SECRET, MPESA_PASSKEY
   ```
2. Start the API:
   ```bash
   ./mvnw spring-boot:run        # Windows: mvnw.cmd spring-boot:run
   ```
3. The API runs at `http://localhost:8080`. Tables are created automatically and products are
   seeded on first run.

To test M-Pesa callbacks locally, expose port 8080 with a tunnel such as ngrok and set
`MPESA_CALLBACK_URL` to `https://<your-tunnel>/api/mpesa/callback`.

## Roadmap

- Restrict order, user and catalogue-management endpoints to authenticated users and
  `ROLE_ADMIN`. They are open at the moment for storefront development.
- Store payment status on the order when the M-Pesa callback arrives.
- Cache the Daraja access token instead of fetching one per request.
- Add integration tests for auth, orders and the payment callback.

## License

See [LICENSE](LICENSE).

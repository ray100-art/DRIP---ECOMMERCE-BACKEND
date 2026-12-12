# DRIP Store — Backend API

REST API for **DRIP**, an online store in Kenya. It serves the catalogue, takes orders from
guests and signed-in customers, collects payment by **M-Pesa STK Push** or cash on
delivery, and gives admins a dashboard for products, photos, orders and customers. It is
built with Spring Boot 3 and serves the
[DRIP storefront](https://github.com/briandungu/DRIP--ECOMMERCE-FRONTED).

[![Build](https://github.com/briandungu/DRIP---ECOMMERCE-BACKEND/actions/workflows/build.yml/badge.svg)](https://github.com/briandungu/DRIP---ECOMMERCE-BACKEND/actions/workflows/build.yml) ![Java](https://img.shields.io/badge/Java-17-orange) ![Spring Boot](https://img.shields.io/badge/Spring_Boot-3.2-6DB33F) ![MySQL](https://img.shields.io/badge/MySQL-8-4479A1)

## Features

- **Accounts.** Register and sign in with BCrypt-hashed passwords and a signed JWT. The
  first admin is created from `ADMIN_EMAIL` / `ADMIN_PASSWORD` on start-up. Forgotten
  passwords are reset from a one-time emailed link (30 minutes); resetting signs out every
  other device.
- **Emails.** Customers get an email when an order is placed, paid, shipped, delivered or
  cancelled, and the shop gets a copy of every new order at `STORE_EMAIL`. Any SMTP service
  works (Brevo's free plan is enough). Emails are sent in the background, so checkout never
  waits for them, and the shop runs without email if `SMTP_HOST` is empty.
- **Catalogue.** Products with categories, sale prices, sizes and stock. A sample catalogue
  is seeded into an empty database. Admins upload product photos, which are stored in the
  database so they survive redeploys.
- **Orders.** Prices, delivery fees and stock are worked out on the server, never trusted
  from the browser. Guests get a private tracking link; signed-in customers also see their
  order history.
- **M-Pesa.** STK Push to Paybill or Till numbers, sandbox or production. Callbacks go to
  a secret URL and are idempotent. Unpaid M-Pesa orders are cancelled and their stock
  released after `UNPAID_ORDER_MINUTES`.
- **Security.** Admin routes need `ROLE_ADMIN`; CORS only allows the storefront origins;
  errors come back as JSON without stack traces. Sign-in pauses for 15 minutes after five
  wrong passwords on an account (or 20 attempts from one device); registrations, reset
  requests, orders (10 an hour per device, since orders hold stock) and M-Pesa prompts
  are limited too.
- **Search engines.** `/sitemap.xml` lists the shop pages, categories and every live product.

## API

| Method | Endpoint | Access | Purpose |
|---|---|---|---|
| `GET` | `/api/health` | public | Health check |
| `GET` | `/api/store/config` | public | Delivery options, payment methods, contact details |
| `GET` | `/api/products` | public | List products (`category`, `q` filters) |
| `GET` | `/api/products/categories` | public | Categories with product counts |
| `GET` | `/api/products/{id}` | public | One product |
| `GET` | `/api/images/{id}` | public | Product photo |
| `POST` | `/api/auth/register`, `/api/auth/login` | public | Create an account / sign in |
| `POST` | `/api/auth/forgot` | public | Email a password-reset link |
| `POST` | `/api/auth/reset` | link holder | Set a new password and sign in |
| `GET` | `/api/auth/me` | signed in | Current user |
| `POST` | `/api/orders` | public | Place an order (guest or signed in) |
| `GET` | `/api/orders/mine` | signed in | My orders |
| `GET` | `/api/orders/track/{token}` | link holder | Track an order |
| `POST` | `/api/orders/track/{token}/cancel` | link holder | Cancel an unpaid order |
| `POST` | `/api/payments/mpesa/{token}` | link holder | Send the M-Pesa prompt |
| `GET` | `/api/payments/mpesa/{token}/status` | link holder | Payment status |
| `POST` | `/api/payments/mpesa/callback/{secret}` | Safaricom | Payment result |
| `GET` | `/api/admin/stats` | admin | Dashboard figures |
| `GET` `POST` `PUT` `DELETE` | `/api/admin/products[/{id}]` | admin | Manage the catalogue |
| `POST` | `/api/admin/images` | admin | Upload a product photo (max 5 MB) |
| `GET` `PUT` | `/api/admin/orders[/{id}]` | admin | List orders, update status or payment |
| `GET` | `/api/admin/customers` | admin | Customers |
| `GET` | `/sitemap.xml` | public | Sitemap for search engines |

## Running locally

**Requirements:** JDK 17 or newer. MySQL is optional.

```bash
# No database needed: uses an H2 file in ./data and an admin of admin@drip.local / admin12345
./mvnw spring-boot:run -Dspring-boot.run.profiles=local      # Windows: mvnw.cmd ...
```

To run against MySQL instead, set the variables in [`.env.example`](.env.example) and run
`./mvnw spring-boot:run`. Tests use an in-memory database: `./mvnw test`.

## Deploying (Render + TiDB Cloud, both free)

1. **Database.** Create a free TiDB Cloud Serverless cluster and a `dripstore` database.
   Copy its JDBC URL, user and password.
2. **API.** On Render: **New → Blueprint**, pick this repo. `render.yaml` builds the
   `Dockerfile` and generates `JWT_SECRET` and `MPESA_CALLBACK_SECRET`. Fill in:
   - `DB_URL`, `DB_USERNAME`, `DB_PASSWORD`
   - `ALLOWED_ORIGINS` — the storefront address, e.g. `https://dripkenya.netlify.app`
   - `PUBLIC_API_URL` — this service's own address, e.g. `https://dripkenya-api.onrender.com`
   - `STORE_URL` — the storefront address, used in email links and the sitemap
   - `ADMIN_EMAIL`, `ADMIN_PASSWORD`, and the shop's contact details
3. **Email.** Create a free [Brevo](https://www.brevo.com) account, verify the address you
   want to send from, and copy the SMTP login and key into `SMTP_USERNAME` and
   `SMTP_PASSWORD`. Set `MAIL_FROM` (e.g. `DRIP <orders@yourshop.co.ke>`) and `STORE_EMAIL`
   (where new-order alerts go).
4. **M-Pesa (optional).** Add the Daraja consumer key, secret and passkey. Keep
   `MPESA_ENV=sandbox` until Safaricom approves the go-live, then switch to `production`
   with your Paybill or Till. Without keys, checkout offers cash on delivery only.

Every setting is described in [`.env.example`](.env.example).

## License

See [LICENSE](LICENSE).

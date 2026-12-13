## Rating 2
- REST: POST, GET, PUT, PATCH, DELETE, 201, 400, 404, 409
- Security: login, registration, three roles, 401, 403
- Frontend: our page, served by the same process at https://bloodbank-adina.duckdns.org
- Config: dev and prod, secrets outside git, health and info
- Integration: timeout, correlation id, one log line
- Delivery: Dockerfile, Actions verify, CD (job deploy after verify, only on push to main), Docker Compose, public health 200 on https://bloodbank-adina.duckdns.org (AWS)
- Frozen: bug fixes only until the defense

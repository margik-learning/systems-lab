# systems-lab

The practice app for the Margik course **End-to-end systems thinking**. You run it on your own computer, measure it, break it and repair it.

It is slow and wasteful in many places **on purpose**. Never use it as a starting point for a real product, and never put it on a public server.

## What you need

- Java 21
- Maven
- Docker (Docker Desktop, or Docker Engine with the Compose plugin)
- About 2 GB of free memory for the first modules, more when you start several copies

The commands are written for Linux and macOS. On Windows, use WSL. A few experiments use Linux-only tools, and the course shows the results for those.

## Start it

```bash
git clone https://github.com/margik-learning/systems-lab.git
cd systems-lab
docker compose up -d
cd app && mvn -DskipTests package && cd ..
java -jar app/target/systems-lab.jar
```

No git? Use **Code > Download ZIP** on this page, unpack it, and rename the folder `systems-lab-main` to `systems-lab`.

The first start of the database creates 200,000 orders with 800,000 items. Give it a minute. Then check, in a second terminal:

```bash
curl -s -D - localhost:8080/api/orders/4711
```

You should see one order and a `Server-Timing` line.

## Extra data for a module

Modules 2 to 10 each have a small data file. Load the one for your module once, before its experiments:

```bash
docker exec -i lab-db psql -U lab -d lab < db/m04.sql     # change 04 to your module
```

Module 4 needs about 1 GB of disk space and about a minute.

## Optional parts

| Command | What it starts |
|---|---|
| `docker compose --profile cache up -d` | Redis, for the cache and the queue |
| `docker compose --profile scale up -d` | a load balancer on port 8088 |
| `docker compose --profile observe up -d` | Grafana on port 3000 |

## Where things are

| Folder | Content |
|---|---|
| `app/` | The app. Shared code is in `lab`, code for one module is in `lab.m01` to `lab.m10`. |
| `db/` | Tables and data |
| `tools/` | Load tools and measuring scripts, with a folder per module |

## If something goes wrong

- **Connection refused:** the app is still starting.
- **The app stops with a database error:** the database is still loading its data. Wait a moment and start the app again.
- **Port already in use:** the lab uses 8080 and 5433, and some experiments use 8090. Stop the other program first.
- **"relation m0... does not exist":** load the data file of that module, see above.
- **Start again from zero:** `docker compose down -v` deletes the lab's database. The next start creates it again.

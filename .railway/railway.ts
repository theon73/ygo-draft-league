// Railway's settings for this project (YGO-94), Railway's Infrastructure as Code. How to change things, and what lives
// here versus in the dashboard: docs/deploy.md, "Railway settings live in the repo". In short: edit, then from the repo
// root `railway config plan` (read it: anything this file leaves out is DELETED, Postgres and its volume included) and
// `railway config apply`. Variables are not managed here (managed: false); they stay in the Railway dashboard.
import { defineRailway, github, postgres, project, service, volume } from "railway/iac";

export default defineRailway(() => {
  const Postgres = postgres("Postgres", { region: "us-west2" });
  Postgres.deploy = { multiRegionConfig: { "us-west2": { numReplicas: 1 } } };
  Postgres.networking = { privateNetworkEndpoint: "postgres" };
  const postgresVolume = volume("postgres-volume", { alerts: { usage: { "100": {}, "80": {}, "95": {} } }, allowOnlineResize: true, region: "us-west2", sizeMB: 5000 });
  // Nightly pg_dump to the private R2 bucket db-backups (YGO-93): a cron job, so it runs once a night and is never
  // restarted. Next to the database, so the dump doesn't cross the country.
  const backup = service("backup", {
    source: github("theon73/ygo-draft-league", { branch: "main", checkSuites: true, rootDirectory: "/backup" }),
    build: { buildEnvironment: "V3", builder: "DOCKERFILE", dockerfilePath: "Dockerfile" },
    deploy: { cronSchedule: "0 9 * * *", restartPolicyType: "NEVER" },
    replicas: { "us-west2": 1 },
  });
  const ygoDraftLeagueBackend = service("ygo-draft-league (backend)", {
    source: github("theon73/ygo-draft-league", { branch: "main", checkSuites: true, rootDirectory: "/backend" }),
    build: { buildEnvironment: "V3", builder: "DOCKERFILE", dockerfilePath: "Dockerfile" },
    healthcheck: "/actuator/health",
    healthcheckTimeout: 180,
    replicas: { "us-west2": 1 },
    networking: { privateNetworkEndpoint: "ygo-draft-league" },
  });

  // The duel service (YGO-111): its own process, so a crash in the engine or a card script can't take the site down.
  // Built from backend/ (it shares the Gradle build) with its own Dockerfile. Reached by the backend over the private
  // network (duel-service.railway.internal:8090) and by browsers' duel sockets through the Worker (DUEL_ORIGIN).
  const duelService = service("duel-service", {
    source: github("theon73/ygo-draft-league", { branch: "main", checkSuites: true, rootDirectory: "/backend" }),
    build: { buildEnvironment: "V3", builder: "DOCKERFILE", dockerfilePath: "duel-service/Dockerfile" },
    healthcheck: "/actuator/health",
    healthcheckTimeout: 180,
    replicas: { "us-west2": 1 },
    networking: { privateNetworkEndpoint: "duel-service" },
  });

  return project("ideal-enchantment", {
    variables: { managed: false },
    resources: [backup, Postgres, ygoDraftLeagueBackend, duelService, postgresVolume],
  });
});

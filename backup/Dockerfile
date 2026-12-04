# Nightly database backup (YGO-93): a Railway cron service, separate from the backend. pg_dump must be at least the
# server's major version (Railway runs PostgreSQL 18), so this follows the official postgres image.
FROM postgres:18-alpine
RUN apk add --no-cache aws-cli
COPY backup.sh /usr/local/bin/backup.sh
USER postgres
ENTRYPOINT ["/bin/sh", "/usr/local/bin/backup.sh"]

#!/usr/bin/env bash
set -euo pipefail

sa_password="Aa1!$(openssl rand -hex 18)"
app_password="Aa1!$(openssl rand -hex 18)"
printf '::add-mask::%s\n' "$sa_password" "$app_password"

cleanup() {
  code=$?
  if (( code != 0 )); then
    docker logs --tail 70 fpoly-ci-web 2>/dev/null || true
    docker logs --tail 40 fpoly-ci-sql 2>/dev/null || true
  fi
  docker rm -f fpoly-ci-web fpoly-ci-sql >/dev/null 2>&1 || true
  docker network rm fpoly-ci >/dev/null 2>&1 || true
}
trap cleanup EXIT

docker network create fpoly-ci >/dev/null
docker run -d --name fpoly-ci-sql --network fpoly-ci --memory 3g \
  -e ACCEPT_EULA=Y -e MSSQL_PID=Developer -e MSSQL_SA_PASSWORD="$sa_password" \
  mcr.microsoft.com/mssql/server:2022-latest >/dev/null

sql() {
  docker exec -i -e SQLCMDPASSWORD="$sa_password" fpoly-ci-sql \
    /opt/mssql-tools18/bin/sqlcmd -S localhost -U sa -C -b -I -l 4 "$@"
}

for attempt in {1..40}; do
  if sql -Q 'SELECT 1' >/dev/null 2>&1; then break; fi
  if (( attempt == 40 )); then echo 'SQL Server did not start.' >&2; exit 1; fi
  sleep 3
done

sql < database.sql
sql <<SQL
CREATE LOGIN [fpoly_ci] WITH PASSWORD=N'$app_password';
GO
USE [CaPheFPOLY];
GO
CREATE USER [fpoly_ci] FOR LOGIN [fpoly_ci];
ALTER ROLE db_datareader ADD MEMBER [fpoly_ci];
ALTER ROLE db_datawriter ADD MEMBER [fpoly_ci];
GRANT EXECUTE ON SCHEMA::dbo TO [fpoly_ci];
GO
SQL

docker run -d --name fpoly-ci-web --network fpoly-ci --memory 512m \
  -p 127.0.0.1:18080:8080 -e FPOLY_DB_USER=fpoly_ci -e FPOLY_DB_PASSWORD="$app_password" \
  -e 'FPOLY_DB_URL=jdbc:sqlserver://fpoly-ci-sql:1433;databaseName=CaPheFPOLY;encrypt=true;trustServerCertificate=true;loginTimeout=8' \
  fpoly-railway-ci >/dev/null

base=http://127.0.0.1:18080/
menu=$(curl --silent --show-error --fail --retry 20 --retry-all-errors --retry-delay 3 --max-time 6 "$base"api/menu)
jq -e '.products | length == 26' <<< "$menu" >/dev/null
product=$(jq -ce '.products[] | select(.name == "Cà phê sữa đá" and .price == 29000)' <<< "$menu")
slot=$(curl --silent --show-error --fail "$base"api/slots | jq -er 'map(select(.remaining > 0))[0].id')
request_id=$(cat /proc/sys/kernel/random/uuid)
payload=$(jq -cn --arg requestId "$request_id" --argjson slot "$slot" --argjson drink "$product" \
  '{channel:"pickup", requestId:$requestId, slot:$slot, name:"FPOLY CI", phone:"0900000950",
    expectedTotal:$drink.price, items:[{id:$drink.id, quantity:1, sugar:"50", ice:"50", expectedPrice:$drink.price}]}')

create_order() {
  curl --silent --show-error --fail -H 'Content-Type: application/json' \
    --data "$payload" "$base"api/orders | jq -er '.id | numbers'
}

first_id=$(create_order)
[[ $(create_order) == "$first_id" ]]

state=$(sql -d CaPheFPOLY -h -1 -W -Q "
  SET NOCOUNT ON;
  SELECT CONCAT(COUNT(*), '|', MAX(b.status), '|', MAX(b.total), '|', MAX(d.quantity))
  FROM dbo.bills b JOIN dbo.bill_details d ON d.order_id=b.id
  WHERE b.request_id='$request_id';" | tr -d '\r\n')
[[ "$state" == '1|pending|29000|1' ]]
checks=$(sql -d CaPheFPOLY -h -1 -W < sql/verify.sql)
[[ $(grep -Ec '^[A-Z_]+[[:space:]]+0[[:space:]]*$' <<< "$checks") == 12 ]]
printf '26 menu products, one order from two identical requests, SQL total 29,000, 12 checks passed.\n'

#!/bin/bash
# Measures the backend as containers on this machine: memory, start time, p95 and failed requests.
#
#   scripts/measure-backend.sh separate|rest|direct
#
#   separate  api, warehouse and finance in a container each; api calls the warehouse over REST
#   rest      all three in api's process; api still calls the warehouse over REST
#   direct    all three in api's process; api calls the warehouse without REST
#
# It builds the images from this working copy with docker/jvm.Dockerfile and never pushes them. The database is a new
# PostgreSQL 15. Everything has a name of this run, publishes no port and is removed at the end, also after a failure.
# Run the modes one after another: the machine's load, printed with the result, changes the numbers.
#
# Needs Docker and a JDK 21 for Gradle.
set -euo pipefail
cd "$(dirname "$0")/.."

mode="${1:-}"
case "$mode" in
  separate | rest | direct) ;;
  *) echo "Usage: $0 separate|rest|direct" >&2; exit 2 ;;
esac

seconds=60
per_second=10
rest_seconds=30

run="aqua-measure-$$"
work="$(mktemp -d)"
label="aqua-measure=$run"
images=()

cleanup() {
  status=$?
  trap - EXIT
  set +e
  if [ "$status" -ne 0 ]; then
    for name in $(docker ps -a --filter "label=$label" --format '{{.Names}}'); do
      echo "--- last lines of $name" >&2
      docker logs --tail 30 "$name" >&2 2>&1
    done
  fi
  docker ps -aq --filter "label=$label" | xargs docker rm -fv >/dev/null 2>&1
  docker network rm "$run" >/dev/null 2>&1
  [ "${#images[@]}" -gt 0 ] && docker rmi "${images[@]}" >/dev/null 2>&1
  rm -rf "$work"
  exit "$status"
}
trap cleanup EXIT
trap 'exit 130' INT
trap 'exit 143' TERM

# Signs the users and the service account in, waits for a service, and sends the load. It runs in a container of its
# own, from the base image of the services.
cat > "$work/Measure.java" <<'JAVA'
import com.sun.net.httpserver.HttpServer;

import java.math.BigInteger;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.Signature;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class Measure {

    static final Path KEY = Path.of("/tmp/key");
    static final String ISSUER = "http://sso.test/realms/aqua-grow";
    static final LocalDate TODAY = LocalDate.now(ZoneId.of("Asia/Kolkata"));
    static final HttpClient HTTP = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).build();

    record Sent(boolean feeding, double millis, String failure) {
    }

    public static void main(String[] args) throws Exception {
        switch (args[0]) {
            case "serve" -> serve();
            case "ready" -> ready(args[1]);
            case "load" -> load(args[1], args[2], args[3], Integer.parseInt(args[4]), Integer.parseInt(args[5]));
            default -> throw new IllegalArgumentException(args[0]);
        }
    }

    static void serve() throws Exception {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        KeyPair pair = generator.generateKeyPair();
        Files.write(KEY, pair.getPrivate().getEncoded());
        RSAPublicKey key = (RSAPublicKey) pair.getPublic();
        String keys = "{\"keys\":[{\"kty\":\"RSA\",\"alg\":\"RS256\",\"use\":\"sig\",\"kid\":\"measure\",\"n\":\""
                + number(key.getModulus()) + "\",\"e\":\"" + number(key.getPublicExponent()) + "\"}]}";
        HttpServer server = HttpServer.create(new InetSocketAddress(8000), 0);
        server.createContext("/", exchange -> {
            String body = exchange.getRequestURI().getPath().equals("/token")
                    ? "{\"expires_in\":300,\"access_token\":\"" + token("aqua-grow-warehouse",
                            "aqua-grow-api-warehouse", "none", "wh_draw", "wh_return", "wh_read") + "\"}"
                    : keys;
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, bytes.length);
            exchange.getResponseBody().write(bytes);
            exchange.close();
        });
        server.start();
    }

    /** Prints when the service was ready, in ms since 1970. */
    static void ready(String url) throws Exception {
        long deadline = System.currentTimeMillis() + Duration.ofMinutes(10).toMillis();
        HttpRequest request = HttpRequest.newBuilder(URI.create(url + "/actuator/health/readiness"))
                .timeout(Duration.ofSeconds(10)).build();
        while (System.currentTimeMillis() < deadline) {
            try {
                if (HTTP.send(request, HttpResponse.BodyHandlers.discarding()).statusCode() == 200) {
                    System.out.println(System.currentTimeMillis());
                    return;
                }
            } catch (java.io.IOException e) {
                // Not listening yet
            }
            Thread.sleep(50);
        }
        throw new IllegalStateException(url + " is not ready");
    }

    static void load(String farm, String warehouse, String finance, int seconds, int perSecond) throws Exception {
        String manager = token("account", "aqua-grow", "company", "Manager");
        String money = token("aqua-grow-finance", "aqua-grow", "company", "Manager");
        String operator = token("aqua-grow-warehouse", "aqua-grow-warehouse", "operator", "warehouse-admin");

        // A company with ponds and batches, one of which may draw feed
        String supplier = id(send("POST", warehouse + "/api/operator/suppliers", operator,
                "{\"name\":\"Supplier\",\"feedTypes\":[\"Grower\"]}"));
        String order = id(send("POST", warehouse + "/api/operator/orders", operator, "{\"supplierId\":\"" + supplier
                + "\",\"feedType\":\"Grower\",\"quantity\":10000,\"pricePerKg\":1}"));
        send("PUT", warehouse + "/api/operator/orders/" + order + "/confirm", operator, "");
        send("PUT", warehouse + "/api/operator/orders/" + order + "/receive", operator, "");
        String item = id(send("GET", warehouse + "/api/operator/stock", operator, null));
        send("PUT", warehouse + "/api/operator/stock/" + item, operator, "{\"sellingPrice\":2}");
        send("POST", warehouse + "/api/operator/companies", operator,
                "{\"companyId\":\"company\",\"name\":\"Company\"}");
        send("POST", warehouse + "/api/operator/companies/company/switch-on", operator, "");
        String batch = null;
        for (int i = 0; i < 10; i++) {
            send("POST", farm + "/api/ponds", manager, "{\"name\":\"Pond " + i + "\",\"status\":\"Active\"}");
            batch = id(send("POST", farm + "/api/batches", manager, "{\"name\":\"Batch " + i + "\"}"));
        }
        String dates = "\"validFrom\":\"" + TODAY + "\",\"validTo\":\"" + TODAY.plusDays(30) + "\"}";
        String access = id(send("POST", farm + "/api/feed-access", manager, "{\"batchId\":\"" + batch
                + "\",\"feedTypes\":[\"Grower\"],\"expectedKgPerDay\":5000," + dates));
        send("POST", warehouse + "/api/operator/access-requests/" + access + "/approve", operator,
                "{\"feedTypes\":[\"Grower\"],\"maxKgPerDay\":5000," + dates);
        String feeding = "{\"batchId\":\"" + batch + "\",\"date\":\"" + TODAY
                + "\",\"feedType\":\"Grower\",\"amount\":0.5,\"time\":\"08:00\"}";

        // 7 reads at the farm, one of which asks the warehouse, 1 at each other service, 2 feedings
        String[][] mix = {
                {"GET", farm + "/api/batches", manager, null},
                {"POST", farm + "/api/feed-logs", manager, feeding},
                {"GET", farm + "/api/ponds", manager, null},
                {"GET", finance + "/api/expenses", money, null},
                {"GET", farm + "/api/feed-logs/batch/" + batch + "/total", manager, null},
                {"GET", farm + "/api/feed-access?batchId=" + batch, manager, null},
                {"POST", farm + "/api/feed-logs", manager, feeding},
                {"GET", warehouse + "/api/operator/stock", operator, null},
                {"GET", farm + "/api/batches/" + batch, manager, null},
                {"GET", farm + "/api/feed-logs/batch/" + batch, manager, null}};
        List<CompletableFuture<Sent>> all = new ArrayList<>();
        long start = System.nanoTime();
        for (int i = 0; i < seconds * perSecond; i++) {
            long due = start + i * 1_000_000_000L / perSecond;
            while (System.nanoTime() < due) {
                Thread.sleep(Math.max(0, (due - System.nanoTime()) / 1_000_000));
            }
            String[] next = mix[i % mix.length];
            // From when it was due, so that a slow answer is not hidden by sending less
            all.add(HTTP.sendAsync(request(next[0], next[1], next[2], next[3]),
                    HttpResponse.BodyHandlers.ofString()).handle((response, error) -> new Sent(
                    next[0].equals("POST"), (System.nanoTime() - due) / 1e6,
                    error != null ? next[1] + ": " + error
                            : response.statusCode() / 100 != 2
                                    ? next[1] + ": " + response.statusCode() + " " + response.body() : null)));
        }
        List<Sent> sent = all.stream().map(CompletableFuture::join).toList();
        sent.stream().filter(one -> one.failure() != null).limit(5)
                .forEach(one -> System.err.println("Failed: " + one.failure()));
        System.out.printf(Locale.ROOT, "%d %d %.0f %.0f %.0f %.0f%n", sent.size(),
                sent.stream().filter(one -> one.failure() != null).count(),
                percentile(sent, 0.5), percentile(sent, 0.95),
                percentile(sent.stream().filter(Sent::feeding).toList(), 0.95), percentile(sent, 1));
    }

    static double percentile(List<Sent> sent, double part) {
        double[] sorted = sent.stream().mapToDouble(Sent::millis).sorted().toArray();
        return sorted[Math.max(0, (int) Math.ceil(part * sorted.length) - 1)];
    }

    static String send(String method, String url, String token, String body) throws Exception {
        HttpResponse<String> response = HTTP.send(request(method, url, token, body),
                HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() / 100 != 2) {
            throw new IllegalStateException(method + " " + url + ": " + response.statusCode() + " "
                    + response.body());
        }
        return response.body();
    }

    static HttpRequest request(String method, String url, String token, String body) {
        return HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(60))
                .header("Authorization", "Bearer " + token).header("Content-Type", "application/json")
                .header("Idempotency-Key", UUID.randomUUID().toString())
                .method(method, body == null ? HttpRequest.BodyPublishers.noBody()
                        : HttpRequest.BodyPublishers.ofString(body)).build();
    }

    static String id(String json) {
        Matcher id = Pattern.compile("\"id\"\\s*:\\s*\"([^\"]+)\"").matcher(json);
        if (!id.find()) {
            throw new IllegalStateException("No id in " + json);
        }
        return id.group(1);
    }

    static String token(String audience, String client, String company, String... roles) {
        long now = System.currentTimeMillis() / 1000;
        String content = encode("{\"alg\":\"RS256\",\"kid\":\"measure\"}") + "." + encode("{\"iss\":\"" + ISSUER
                + "\",\"sub\":\"user\",\"aud\":\"" + audience + "\",\"azp\":\"" + client + "\",\"iat\":" + now
                + ",\"exp\":" + (now + 3600) + ",\"tenant_id\":\"" + company + "\",\"tenant_name\":\"Company\""
                + ",\"realm_access\":{\"roles\":[\"" + String.join("\",\"", roles) + "\"]}}");
        try {
            Signature signature = Signature.getInstance("SHA256withRSA");
            signature.initSign(KeyFactory.getInstance("RSA")
                    .generatePrivate(new PKCS8EncodedKeySpec(Files.readAllBytes(KEY))));
            signature.update(content.getBytes(StandardCharsets.UTF_8));
            return content + "." + Base64.getUrlEncoder().withoutPadding().encodeToString(signature.sign());
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    static String encode(String json) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(json.getBytes(StandardCharsets.UTF_8));
    }

    static String number(BigInteger value) {
        byte[] bytes = value.toByteArray();
        return Base64.getUrlEncoder().withoutPadding()
                .encodeToString(bytes[0] == 0 ? Arrays.copyOfRange(bytes, 1, bytes.length) : bytes);
    }
}
JAVA

say() { echo "[$(date +%H:%M:%S)] $*" >&2; }
machine_load() { uptime | sed 's/.*load average[s]*: *//'; }

# build <service> <port>
build() {
  ./gradlew ":$1:bootJar" --console=plain -q >&2
  # Recorded first, so that an interrupted build leaves no image behind
  images+=("$run-$1")
  docker build -q -f docker/jvm.Dockerfile --build-arg "PORT=$2" -t "$run-$1" "$1/build/libs" >/dev/null
}

# start <container> <docker run arguments...>; the container is also reachable by its name without the run's
start() {
  local name="$1"
  shift
  docker run -d --name "$run-$name" --network "$run" --network-alias "$name" --label "$label" "$@" >/dev/null
}

# wait_for <what> <command...>: tries the command for two minutes, then gives up
wait_for() {
  local what="$1"
  shift
  for _ in $(seq 120); do
    "$@" 2>/dev/null && return
    sleep 1
  done
  echo "Not ready: $what" >&2
  exit 1
}

measure() { docker exec "$run-tool" java -cp /tmp Measure "$@"; }

sql() { docker exec -i "$run-postgres" psql -X -q -v ON_ERROR_STOP=1 "$@"; }

login=(-e "JWT_ISSUER_URI=http://sso.test/realms/aqua-grow" -e "JWT_JWK_SET_URI=http://tool:8000/certs")
database="jdbc:postgresql://postgres:5432/aquagrow"
farm_env=("${login[@]}"
  -e "SPRING_DATASOURCE_URL=$database" -e SPRING_DATASOURCE_USERNAME=aquagrow -e SPRING_DATASOURCE_PASSWORD=measure)
warehouse_env=(
  -e "WAREHOUSE_SPRING_DATASOURCE_URL=$database" -e WAREHOUSE_SPRING_DATASOURCE_USERNAME=aquagrow_warehouse
  -e WAREHOUSE_SPRING_DATASOURCE_PASSWORD=measure
  -e WAREHOUSE_OPERATOR_TENANT_ID=operator -e WAREHOUSE_TIME_ZONE=Asia/Kolkata)
finance_env=(
  -e "FINANCE_SPRING_DATASOURCE_URL=$database" -e FINANCE_SPRING_DATASOURCE_USERNAME=aquagrow_finance
  -e FINANCE_SPRING_DATASOURCE_PASSWORD=measure -e FINANCE_TIME_ZONE=Asia/Kolkata)
rest_env=(
  -e WAREHOUSE_SYSTEM_TOKEN_URI=http://tool:8000/token -e WAREHOUSE_SYSTEM_CLIENT_ID=aqua-grow-api-warehouse
  -e WAREHOUSE_SYSTEM_CLIENT_SECRET=measure)

# As the deployment of the combined api. No swap, as in Kubernetes
limit_mib=768
limit_cpus=1
limits=(--memory "${limit_mib}m" --memory-swap "${limit_mib}m" --cpus "$limit_cpus")
java_options="-Xmx256m -XX:+ExitOnOutOfMemoryError"
combined_env=(-e AQUAGROW_MODULES=warehouse,finance -e "JAVA_TOOL_OPTIONS=$java_options")

# start_service <service>: one container of the mode under test
start_service() {
  case "$mode-$1" in
    separate-api)
      start api "${limits[@]}" "${farm_env[@]}" "${rest_env[@]}" -e WAREHOUSE_URL=http://warehouse:8092 "$run-api" ;;
    separate-warehouse) start warehouse "${limits[@]}" "${login[@]}" "${warehouse_env[@]}" "$run-warehouse" ;;
    separate-finance) start finance "${limits[@]}" "${login[@]}" "${finance_env[@]}" "$run-finance" ;;
    rest-api)
      start api "${limits[@]}" "${farm_env[@]}" "${warehouse_env[@]}" "${finance_env[@]}" "${combined_env[@]}" \
        "${rest_env[@]}" -e WAREHOUSE_URL=http://localhost:8092 "$run-api" ;;
    direct-api)
      start api "${limits[@]}" "${farm_env[@]}" "${warehouse_env[@]}" "${finance_env[@]}" "${combined_env[@]}" \
        -e WAREHOUSE_DIRECT=true "$run-api" ;;
  esac
}

port_of() { case "$1" in api) echo 8080 ;; warehouse) echo 8092 ;; finance) echo 8093 ;; esac; }

if [ "$mode" = separate ]; then
  # One after another, so that they do not slow each other down
  services=(warehouse finance api)
  warehouse_url=http://warehouse:8092
  finance_url=http://finance:8093
  settings="no Java options (the repository shows no limits for the separate services)"
else
  services=(api)
  warehouse_url=http://api:8092
  finance_url=http://api:8093
  settings="$java_options"
fi

# What the kernel counts without the files it can drop, as Kubernetes and docker stats do, in MiB
memory_of() {
  docker exec "$run-$1" sh -c 'echo $(( ($(cat /sys/fs/cgroup/memory.current) - $(awk "/^inactive_file /{print \$2}" /sys/fs/cgroup/memory.stat)) / 1048576 ))'
}

memory() {
  local total=0 parts="" service mib
  for service in "${services[@]}"; do
    mib="$(memory_of "$service")"
    total=$((total + mib))
    parts="$parts${parts:+ + }$service $mib"
  done
  if [ "${#services[@]}" -gt 1 ]; then echo "$total MiB ($parts)"; else echo "$total MiB"; fi
}

say "Building the images"
build api 8080
if [ "$mode" = separate ]; then
  build warehouse 8092
  build finance 8093
fi

say "Preparing the database"
docker network create --label "$label" "$run" >/dev/null
start postgres --tmpfs /var/lib/postgresql/data -e POSTGRES_PASSWORD=measure postgres:15-alpine
docker create --name "$run-tool" --network "$run" --network-alias tool --label "$label" amazoncorretto:21-alpine \
  sh -c 'cd /tmp && javac Measure.java && exec java -cp /tmp Measure serve' >/dev/null
docker cp -q "$work/Measure.java" "$run-tool:/tmp/Measure.java"
docker start "$run-tool" >/dev/null
# Over TCP: the first server of the image listens on its socket only, and is stopped again
wait_for "PostgreSQL" docker exec "$run-postgres" pg_isready -q -h 127.0.0.1 -U postgres
wait_for "the key server in the tool container" \
  docker exec "$run-tool" wget -q -O /dev/null http://localhost:8000/certs
sql -U postgres -c "CREATE ROLE aquagrow LOGIN CREATEROLE NOSUPERUSER PASSWORD 'measure'"
sql -U postgres -c "CREATE DATABASE aquagrow OWNER aquagrow"
# As production has it: the api's tables first, then the users and schemas of the others, then their tables
start api "${farm_env[@]}" "$run-api"
measure ready http://api:8080 >/dev/null
docker rm -f "$run-api" >/dev/null
sql -U postgres -d aquagrow -c "REVOKE ALL ON SCHEMA public FROM PUBLIC"
sql -U aquagrow -d aquagrow -v warehouse_password=measure < scripts/warehouse-db-user.sql
sql -U aquagrow -d aquagrow -v finance_password=measure < scripts/finance-db-user.sql
for service in "${services[@]}"; do
  start_service "$service"
  measure ready "http://$service:$(port_of "$service")" >/dev/null
done
for service in "${services[@]}"; do docker rm -f "$run-$service" >/dev/null; done

say "Starting $mode"
load_before="$(machine_load)"
started=""
for service in "${services[@]}"; do
  start_service "$service"
  ready="$(measure ready "http://$service:$(port_of "$service")")"
  # Both from the clock of the machine that runs the containers
  since="$(docker exec "$run-tool" date -d "$(docker inspect -f '{{.State.StartedAt}}' "$run-$service" \
    | cut -c1-19 | tr T ' ')" +%s)"
  started="$started${started:+, }$service $((ready / 1000 - since)) s"
done

sleep "$rest_seconds"
at_rest="$(memory)"

say "Sending $per_second requests a second for $seconds s"
read -r sent failed p50 p95 p95_feedings slowest \
  <<< "$(measure load http://api:8080 "$warehouse_url" "$finance_url" "$seconds" "$per_second")"
[ -n "$slowest" ] || { echo "The load did not run" >&2; exit 1; }
after_load="$(memory)"
load_after="$(machine_load)"

# Both sides' records, and which way the draws went
records="$(sql -U postgres -d aquagrow -At -F ' ' -c "select (select count(*) from feed_logs),
  (select count(*) from warehouse.feed_issues where returned_kg = 0),
  (select count(*) from feed_draws where state = 'PENDING'),
  (select 10000 - on_hand_kg from warehouse.stock_items)")"
read -r logs issues pending drawn <<< "$records"
direct_calls="$(docker logs "$run-api" 2>&1 | grep -c 'Direct call for company .*: draw$' || true)"
warehouse_container=api
[ "$mode" = separate ] && warehouse_container=warehouse
rest_calls="$(docker logs "$run-$warehouse_container" 2>&1 | grep -c 'Service call for company .*: POST /api/draws$' || true)"

cat <<RESULT
Mode                    $mode
Limits per container    $limit_mib MiB without swap, $limit_cpus CPU, $settings
Service containers      ${#services[@]}, allowed $((${#services[@]} * limit_cpus)) CPU and $((${#services[@]} * limit_mib)) MiB in all
Memory at rest          $at_rest, $rest_seconds s after the start
Memory after the load   $after_load
Start until ready       $started
Requests                $sent sent, $failed failed
p50 / p95 / slowest     $p50 / $p95 / $slowest ms
p95 of the feedings     $p95_feedings ms
Records                 $logs feed logs, $issues issues, $drawn kg drawn, $pending pending
Draws by REST / direct  $rest_calls / $direct_calls
Machine load            $load_before before the start; $load_after after the load
RESULT

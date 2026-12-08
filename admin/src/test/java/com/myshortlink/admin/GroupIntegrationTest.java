package com.myshortlink.admin;

import com.jayway.jsonpath.DocumentContext;
import com.jayway.jsonpath.JsonPath;
import com.sun.net.httpserver.HttpServer;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;

import static org.assertj.core.api.Assertions.assertThat;

@EnabledIfEnvironmentVariable(named = "SHORTLINK_TEST_ADMIN_DB_URL", matches = ".+")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "server.address=127.0.0.1", "management.health.redis.enabled=false", "short-link.group.max-num=2"
})
class GroupIntegrationTest {

    private static final String GROUP_PATH = "/api/short-link/admin/v1/group";
    private static final String ADMIN_PATH = "/api/short-link/admin/v1";
    private static final String RECYCLE_PATH = ADMIN_PATH + "/recycle-bin";
    private static final String BATCH_PATH = ADMIN_PATH + "/create/batch";
    private static final ConcurrentLinkedQueue<String> MANAGEMENT_REQUESTS = new ConcurrentLinkedQueue<>();
    private static final ConcurrentLinkedQueue<String> RECYCLE_REQUESTS = new ConcurrentLinkedQueue<>();
    private static final ConcurrentLinkedQueue<String> BATCH_REQUESTS = new ConcurrentLinkedQueue<>();
    private static final ConcurrentHashMap<String, Long> NON_DELETED_COUNTS = new ConcurrentHashMap<>();
    private static HttpServer project;

    @LocalServerPort
    private int port;
    @Autowired
    private JdbcTemplate jdbcTemplate;
    private final HttpClient client = HttpClient.newHttpClient();

    @DynamicPropertySource
    static void configure(DynamicPropertyRegistry registry) throws IOException {
        project = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        project.createContext("/internal/groups/", exchange -> {
            try (exchange) {
                String path = exchange.getRequestURI().getPath();
                if ("/internal/groups/short-link-counts".equals(path)) {
                    String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
                    List<String> gids = JsonPath.read(body, "$");
                    writeJson(exchange, "{\"code\":\"0\",\"message\":null,\"data\":{\""
                            + gids.get(0).toLowerCase(Locale.ROOT)
                            + "\":3},\"requestId\":null,\"success\":true}");
                    return;
                }
                if (path.endsWith("/non-deleted-count")) {
                    String[] segments = path.split("/");
                    String gid = segments.length >= 4 ? segments[3] : "";
                    long count = NON_DELETED_COUNTS.getOrDefault(gid.toLowerCase(Locale.ROOT), 0L);
                    writeJson(exchange, "{\"code\":\"0\",\"message\":null,\"data\":" + count + "}");
                    return;
                }
                exchange.sendResponseHeaders(404, -1);
            }
        });
        project.createContext("/api/short-link/v1/create", exchange -> {
            try (exchange) {
                String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
                MANAGEMENT_REQUESTS.add(exchange.getRequestMethod() + " " + body);
                writeJson(exchange, """
                        {"code":"0","data":{"shortUri":"Ab0123","originUrl":"https://example.com/start",
                         "gid":"%s","fullShortUrl":"http://127.0.0.1:8000/Ab0123"}}
                        """.formatted(JsonPath.<String>read(body, "$.gid")));
            }
        });
        project.createContext("/internal/short-links/page", exchange -> {
            try (exchange) {
                MANAGEMENT_REQUESTS.add(exchange.getRequestMethod() + " " + exchange.getRequestURI().getRawQuery());
                writeJson(exchange, """
                        {"code":"0","data":{"records":[{"shortUri":"Ab0123","validDate":"2099-01-01 12:00:00"}],
                        "total":1,"current":1,"size":10,"pages":1}}
                        """);
            }
        });
        project.createContext("/internal/short-links/update", exchange -> {
            try (exchange) {
                MANAGEMENT_REQUESTS.add(exchange.getRequestMethod() + " "
                        + new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
                writeJson(exchange, "{\"code\":\"A000001\",\"message\":\"Short link not found in the source group\"}");
            }
        });
        project.createContext("/internal/short-links/create/batch", exchange -> {
            try (exchange) {
                String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
                BATCH_REQUESTS.add(exchange.getRequestMethod() + " " + body);
                if (JsonPath.<List<?>>read(body, "$.originUrls").isEmpty()) {
                    writeJson(exchange, "{\"code\":\"A000001\",\"message\":\"A batch must contain 1 to 100 origin URLs\"}");
                    return;
                }
                writeJson(exchange, """
                        {"code":"0","data":{"total":1,
                         "baseLinkInfos":[{"describe":"=1+1","fullShortUrl":"http://127.0.0.1:8000/Ab0123",
                                           "originUrl":"https://example.com/start"}],
                         "failures":[{"index":2,"message":"Origin URL must be a valid HTTP or HTTPS URL"}]}}
                        """);
            }
        });
        project.createContext("/internal/short-links/recycle-bin/", exchange -> {
            try (exchange) {
                String path = exchange.getRequestURI().getPath();
                if ("GET".equals(exchange.getRequestMethod())) {
                    String query = exchange.getRequestURI().getRawQuery();
                    RECYCLE_REQUESTS.add("GET " + path + "?" + query);
                    writeJson(exchange, """
                            {"code":"0","data":{"records":[],"total":0,"current":2,"size":3,"pages":0}}
                            """);
                    return;
                }
                String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
                RECYCLE_REQUESTS.add("POST " + path + " " + body);
                if (path.endsWith("/remove")) {
                    writeJson(exchange, """
                            {"code":"A000001","message":"Short link is not in the required state"}
                            """);
                    return;
                }
                writeJson(exchange, "{\"code\":\"0\"}");
            }
        });
        project.start();
        registry.add("short-link.project-uri", () -> "http://127.0.0.1:" + project.getAddress().getPort());
        registry.add("spring.datasource.url", () -> System.getenv("SHORTLINK_TEST_ADMIN_DB_URL"));
        registry.add("spring.datasource.username", () -> System.getenv().getOrDefault("SHORTLINK_TEST_ADMIN_DB_USERNAME", "root"));
        registry.add("spring.datasource.password", () -> System.getenv().getOrDefault("SHORTLINK_TEST_ADMIN_DB_PASSWORD", ""));
    }

    @AfterAll
    static void stopProject() {
        if (project != null) {
            project.stop(0);
        }
    }

    @Test
    void managesOnlyOwnedGroupsAndRollsBackInvalidSort() throws Exception {
        String owner = addUser();
        String other = addUser();

        assertThat(code(send("GET", GROUP_PATH, null, null))).isEqualTo("A000001");
        assertThat(send("GET", GROUP_PATH, owner, null).<List<?>>read("$.data")).isEmpty();
        assertThat(code(send("POST", GROUP_PATH, owner, "{\"name\":\"First\"}"))).isEqualTo("0");

        HttpRequest second = request("POST", GROUP_PATH, owner, "{\"name\":\"Second\"}");
        CompletableFuture<HttpResponse<String>> attempt1 = client.sendAsync(second, HttpResponse.BodyHandlers.ofString());
        CompletableFuture<HttpResponse<String>> attempt2 = client.sendAsync(second, HttpResponse.BodyHandlers.ofString());
        assertThat(List.of(code(parse(attempt1.get())), code(parse(attempt2.get()))))
                .containsExactlyInAnyOrder("0", "A000001");

        var groups = send("GET", GROUP_PATH, owner, null);
        assertThat(groups.<List<?>>read("$.data")).hasSize(2);
        assertThat(groups.<Integer>read("$.data[0].shortLinkCount")).isEqualTo(3);
        assertThat(groups.<Integer>read("$.data[1].shortLinkCount")).isZero();
        String first = groups.read("$.data[0].gid");
        String last = groups.read("$.data[1].gid");
        NON_DELETED_COUNTS.put(first.toLowerCase(Locale.ROOT), 3L);
        String update = "{\"gid\":\"" + last + "\",\"name\":\"Renamed\"}";
        assertThat(send("GET", GROUP_PATH, other, null).<List<?>>read("$.data")).isEmpty();
        assertThat(code(send("PUT", GROUP_PATH, other, update))).isEqualTo("A000001");
        assertThat(code(send("DELETE", GROUP_PATH + "?gid=" + last, other, null))).isEqualTo("A000001");
        assertThat(code(send("DELETE", GROUP_PATH + "?gid=" + first, owner, null))).isEqualTo("A000001");
        assertThat(code(send("PUT", GROUP_PATH, owner, update))).isEqualTo("0");

        assertThat(code(send("POST", GROUP_PATH + "/sort", owner, "[" + order(last, 5) + "]"))).isEqualTo("0");
        assertThat(code(send("POST", GROUP_PATH + "/sort", owner,
                "[" + order(last, 1) + "," + order(first, 2) + "]"))).isEqualTo("0");
        assertThat(code(send("POST", GROUP_PATH + "/sort", owner,
                "[" + order(last, 9) + "," + order("unknown", 8) + "]"))).isEqualTo("A000001");
        var sorted = send("GET", GROUP_PATH, owner, null);
        assertThat(sorted.<String>read("$.data[0].gid")).isEqualTo(first);
        assertThat(sorted.<Integer>read("$.data[1].sortOrder")).isEqualTo(1);
        assertThat(sorted.<String>read("$.data[1].name")).isEqualTo("Renamed");
        assertThat(code(send("DELETE", GROUP_PATH + "?gid=" + last, owner, null))).isEqualTo("0");
        assertThat(send("GET", GROUP_PATH, owner, null).<List<?>>read("$.data")).hasSize(1);
        assertThat(jdbcTemplate.queryForObject("SELECT del_flag FROM t_group WHERE gid = ?", Integer.class, last)).isEqualTo(1);
        assertThat(code(send("POST", GROUP_PATH, owner, "{\"name\":\"Replacement\"}"))).isEqualTo("0");
    }

    @Test
    void checksOwnershipBeforeForwardingShortLinkManagement() throws Exception {
        String owner = addUser();
        String other = addUser();
        String source = addGroup(owner);
        String target = addGroup(owner);
        String foreign = addGroup(other);
        String create = """
                {"originUrl":"https://example.com/start","gid":"%s","validDateType":1,"validDate":"2099-01-01 12:00:00"}
                """;
        String update = """
                {"shortUri":"Ab0123","originUrl":"https://example.com/changed","originGid":"%s","gid":"%s"}
                """;
        assertThat(code(send("POST", ADMIN_PATH + "/create", owner, create.formatted(foreign)))).isEqualTo("A000001");
        assertThat(code(send("GET", ADMIN_PATH + "/page?gid=" + foreign, owner, null))).isEqualTo("A000001");
        assertThat(code(send("POST", ADMIN_PATH + "/update", owner, update.formatted(source, target)))).isEqualTo("A000001");
        assertThat(code(send("PUT", ADMIN_PATH + "/update", owner, update.formatted(foreign, target)))).isEqualTo("A000001");
        assertThat(code(send("PUT", ADMIN_PATH + "/update", owner, update.formatted(source, foreign)))).isEqualTo("A000001");
        assertThat(MANAGEMENT_REQUESTS).isEmpty();

        var created = send("POST", ADMIN_PATH + "/create", owner, create.formatted(source));
        assertThat(code(created)).isEqualTo("0");
        assertThat(created.<String>read("$.data.shortUri")).isEqualTo("Ab0123");
        var page = send("GET", ADMIN_PATH + "/page?gid=" + source, owner, null);
        assertThat(page.<String>read("$.data.records[0].validDate")).isEqualTo("2099-01-01 12:00:00");
        var failure = send("PUT", ADMIN_PATH + "/update", owner, update.formatted(source, target));
        assertThat(code(failure)).isEqualTo("A000001");
        assertThat(failure.<String>read("$.message")).isEqualTo("Short link not found in the source group");
        assertThat(MANAGEMENT_REQUESTS).satisfiesExactly(
                request -> assertThat(request).startsWith("POST ").contains("2099-01-01 12:00:00", "\"createdType\":1"),
                request -> assertThat(request).startsWith("GET ").contains("gid=" + source, "current=1", "size=10"),
                request -> assertThat(request).startsWith("PUT ").contains(source, target));
    }

    @Test
    void forwardsRecycleBinRequestsOnlyForActiveOwnedGroups() throws Exception {
        String owner = addUser();
        String other = addUser();
        String first = addGroup(owner);
        String second = addGroup(owner);
        String removed = addGroup(owner);
        String foreign = addGroup(other);
        jdbcTemplate.update("UPDATE t_group SET del_flag = 1 WHERE gid = ?", removed);
        String body = """
                {"gid":"%s","shortUri":"Ab0123"}
                """;

        assertThat(code(send("GET", RECYCLE_PATH + "/page", null, null))).isEqualTo("A000001");
        for (String action : List.of("/save", "/recover", "/remove")) {
            assertThat(code(send("POST", RECYCLE_PATH + action, owner, body.formatted(foreign)))).isEqualTo("A000001");
        }
        assertThat(code(send("POST", RECYCLE_PATH + "/save", owner, body.formatted(removed)))).isEqualTo("A000001");
        assertThat(RECYCLE_REQUESTS).isEmpty();

        assertThat(code(send("POST", RECYCLE_PATH + "/save", owner, body.formatted(first)))).isEqualTo("0");
        var page = send("GET", RECYCLE_PATH + "/page?current=2&size=3&gidList=" + foreign, owner, null);
        assertThat(code(page)).isEqualTo("0");
        assertThat(page.<Integer>read("$.data.current")).isEqualTo(2);
        assertThat(code(send("POST", RECYCLE_PATH + "/recover", owner, body.formatted(first)))).isEqualTo("0");
        var error = send("POST", RECYCLE_PATH + "/remove", owner, body.formatted(first));
        assertThat(code(error)).isEqualTo("A000001");
        assertThat(error.<String>read("$.message")).isEqualTo("Short link is not in the required state");
        assertThat(RECYCLE_REQUESTS).satisfiesExactly(
                request -> assertThat(request).startsWith("POST /internal/short-links/recycle-bin/save ").contains(first),
                request -> assertThat(request).startsWith("GET /internal/short-links/recycle-bin/page?")
                        .contains("gidList=" + first, "gidList=" + second, "current=2", "size=3")
                        .doesNotContain(foreign, removed),
                request -> assertThat(request).startsWith("POST /internal/short-links/recycle-bin/recover ").contains(first),
                request -> assertThat(request).startsWith("POST /internal/short-links/recycle-bin/remove ").contains(first));
    }

    @Test
    void exportsBatchResultsAndOnlyForwardsOwnedGroups() throws Exception {
        String owner = addUser();
        String gid = addGroup(owner);
        String foreign = addGroup(addUser());
        String body = """
                {"gid":"%s","originUrls":["https://example.com/start","ftp://example.com/bad"],
                 "describes":["=1+1","bad"],"validDateType":1,"validDate":"2099-01-01 12:00:00"}
                """;
        assertThat(code(send("POST", BATCH_PATH, owner, body.formatted(foreign)))).isEqualTo("A000001");
        assertThat(BATCH_REQUESTS).isEmpty();

        var response = client.send(request("POST", BATCH_PATH, owner, body.formatted(gid.toUpperCase(Locale.ROOT))),
                HttpResponse.BodyHandlers.ofByteArray());
        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.headers().firstValue("Content-Type"))
                .contains("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");
        assertThat(response.headers().firstValue("Content-Disposition"))
                .hasValueSatisfying(value -> assertThat(value).contains("attachment", "short-links.xlsx"));
        try (var workbook = new XSSFWorkbook(new ByteArrayInputStream(response.body()))) {
            var links = workbook.getSheetAt(0);
            assertThat(links.getRow(0).getCell(1).getStringCellValue()).isEqualTo("短链接");
            assertThat(links.getLastRowNum()).isEqualTo(1);
            assertThat(links.getRow(1).getCell(0).getCellType()).isEqualTo(CellType.STRING);
            assertThat(links.getRow(1).getCell(0).getStringCellValue()).isEqualTo("=1+1");
            assertThat(links.getRow(1).getCell(2).getStringCellValue()).isEqualTo("https://example.com/start");
            var error = workbook.getSheet("失败明细").getRow(1);
            assertThat(error.getCell(0).getNumericCellValue()).isEqualTo(2D);
            assertThat(error.getCell(1).getStringCellValue()).contains("HTTP or HTTPS");
        }
        assertThat(BATCH_REQUESTS).singleElement().satisfies(request -> assertThat(request)
                .startsWith("POST ").contains("\"gid\":\"" + gid + "\"", "\"createdType\":1", "2099-01-01 12:00:00"));

        var invalid = send("POST", BATCH_PATH, owner, "{\"gid\":\"" + gid + "\",\"originUrls\":[]}");
        assertThat(code(invalid)).isEqualTo("A000001");
        assertThat(invalid.<String>read("$.message")).contains("1 to 100");
    }

    private static void writeJson(com.sun.net.httpserver.HttpExchange exchange, String json) throws IOException {
        byte[] response = json.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json");
        exchange.sendResponseHeaders(200, response.length);
        exchange.getResponseBody().write(response);
    }

    private String addGroup(String owner) {
        String gid = UUID.randomUUID().toString().replace("-", "").substring(0, 14);
        jdbcTemplate.update("INSERT INTO t_group (gid, username, name) VALUES (?, ?, ?)", gid, owner, "Short links");
        return gid;
    }

    private String addUser() {
        String username = "group_test_" + UUID.randomUUID();
        jdbcTemplate.update("INSERT INTO t_user (username, password) VALUES (?, ?)", username, "unused-test-value");
        return username;
    }

    private static String order(String gid, int order) {
        return "{\"gid\":\"" + gid + "\",\"sortOrder\":" + order + "}";
    }

    private static String code(DocumentContext response) {
        return response.read("$.code");
    }

    private DocumentContext send(String method, String path, String username, String body) throws Exception {
        return parse(client.send(request(method, path, username, body), HttpResponse.BodyHandlers.ofString()));
    }

    private static DocumentContext parse(HttpResponse<String> response) {
        assertThat(response.statusCode()).isEqualTo(200);
        return JsonPath.parse(response.body());
    }

    private HttpRequest request(String method, String path, String username, String body) {
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
                .timeout(Duration.ofSeconds(10));
        if (username != null) {
            builder.header("username", username);
        }
        if (body == null) {
            return builder.method(method, HttpRequest.BodyPublishers.noBody()).build();
        }
        return builder.header("Content-Type", "application/json")
                .method(method, HttpRequest.BodyPublishers.ofString(body)).build();
    }
}

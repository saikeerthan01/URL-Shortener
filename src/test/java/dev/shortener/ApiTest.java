package dev.shortener;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest(
    properties = {
      "spring.datasource.url=jdbc:h2:mem:checks;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE",
      "spring.datasource.username=sa",
      "spring.datasource.password="
    })
@AutoConfigureMockMvc
class ApiTest {
  @Autowired MockMvc mvc;
  @Autowired ObjectMapper mapper;

  String register(String name) throws Exception {
    var r =
        mvc.perform(
                post("/api/register")
                    .contentType("application/json")
                    .content(
                        "{\"email\":\""
                            + name
                            + "@example.org\",\"password\":\"long-test-password\"}"))
            .andExpect(status().isOk())
            .andReturn();
    return "Bearer " + mapper.readTree(r.getResponse().getContentAsString()).get("token").asText();
  }

  String path = "/api/links", auth = "Authorization", json = "application/json";
  String body = "{\"destination\":\"https://example.org\",\"alias\":\"brief\"}";

  @Test
  void permissions() throws Exception {
    mvc.perform(get(path)).andExpect(status().isUnauthorized());
    var a = register("alice");
    var b = register("bob");
    mvc.perform(post(path).header(auth, a).contentType(json).content(body))
        .andExpect(status().isOk());
    mvc.perform(post(path).header(auth, b).contentType(json).content(body))
        .andExpect(status().isConflict());
    mvc.perform(put(path + "/brief").header(auth, b).contentType(json).content(body))
        .andExpect(status().isNotFound());
    mvc.perform(delete(path + "/brief").header(auth, b)).andExpect(status().isNotFound());
    mvc.perform(get("/s/brief"))
        .andExpect(status().isSeeOther())
        .andExpect(header().string("Location", "https://example.org"));
    mvc.perform(get(path).header(auth, a)).andExpect(jsonPath("$[0].code").value("brief"));
    mvc.perform(get(path + "/brief/stats").header(auth, b)).andExpect(status().isNotFound());
    for (int k = 0; k < 30; k++) {
      var r =
          mvc.perform(get(path + "/brief/stats").header(auth, a))
              .andExpect(status().isOk())
              .andReturn();
      if (mapper.readTree(r.getResponse().getContentAsString()).path("total").asInt() == 1) return;
      Thread.sleep(100);
    }
    Assertions.fail("Visit missing");
  }

  @Test
  void invalidInput() throws Exception {
    var a = register("val");
    for (String bad : new String[] {"javascript:alert(1)", "file:///tmp/a", "invalid"})
      mvc.perform(
              post(path)
                  .header(auth, a)
                  .contentType(json)
                  .content(body.replace("https://example.org", bad)))
          .andExpect(status().isBadRequest());
  }

  @Test
  void locked() throws Exception {
    var a = register("visitor");
    mvc.perform(
            post(path)
                .header(auth, a)
                .contentType(json)
                .content(body.replace("\"brief\"", "\"private\",\"password\":\"hello\"")))
        .andExpect(status().isOk());
    mvc.perform(get("/s/private")).andExpect(status().isOk());
    mvc.perform(post("/s/private").param("password", "wrong")).andExpect(status().isForbidden());
    mvc.perform(post("/s/private").param("password", "hello")).andExpect(status().isSeeOther());
    mvc.perform(delete(path + "/private").header(auth, a)).andExpect(status().isOk());
    mvc.perform(get("/s/private")).andExpect(status().isNotFound());
  }
}

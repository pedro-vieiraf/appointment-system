package com.pedrovieira.appointmentsystem;

import static org.mockito.Mockito.doReturn;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.pedrovieira.appointmentsystem.dto.request.LoginRequest;
import com.pedrovieira.appointmentsystem.dto.request.RegisterRequest;
import java.time.Clock;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

@SpringBootTest(properties = {"jwt.expiration=15m", "auth.login.rate-limit=3"})
@AutoConfigureMockMvc
@Transactional
class LoginRateLimitIntegrationTest {

  private static final String PASSWORD = "correctPassword";
  private static final Instant NOW = Instant.parse("2030-01-06T12:00:00Z");

  @Autowired
  private MockMvc mockMvc;
  @Autowired
  private JsonMapper jsonMapper;
  @Autowired
  private JdbcTemplate jdbc;
  @MockitoSpyBean
  private Clock clock;

  private final String email = UUID.randomUUID() + "@example.test";
  private final String address = UUID.randomUUID().toString();
  private final String otherAddress = UUID.randomUUID().toString();

  @BeforeEach
  void registerUser() throws Exception {
    doReturn(NOW).when(clock).instant();
    mockMvc.perform(post("/auth/register").contentType(MediaType.APPLICATION_JSON)
            .content(jsonMapper.writeValueAsString(
                new RegisterRequest("Login User", email, PASSWORD))))
        .andExpect(status().isCreated());
  }

  @AfterEach
  void removeCounters() {
    jdbc.update("delete from login_attempt_limits where client_address in (?, ?)",
        address, otherAddress);
  }

  @Test
  void blocksTheAddressAfterFailuresUntilTheWindowEnds() throws Exception {
    for (int attempt = 0; attempt < 3; attempt++) {
      login("wrongPassword", address).andExpect(status().isUnauthorized());
    }
    login(PASSWORD, address).andExpect(status().isTooManyRequests())
        .andExpect(header().string(HttpHeaders.RETRY_AFTER, "900"));
    login(PASSWORD, otherAddress).andExpect(status().isOk());

    doReturn(NOW.plusSeconds(900)).when(clock).instant();
    login(PASSWORD, address).andExpect(status().isOk());
  }

  @Test
  void successfulLoginsNeitherCountNorEraseFailures() throws Exception {
    login("wrongPassword", address).andExpect(status().isUnauthorized());
    login("wrongPassword", address).andExpect(status().isUnauthorized());
    for (int attempt = 0; attempt < 4; attempt++) {
      login(PASSWORD, address).andExpect(status().isOk());
    }
    login("wrongPassword", address).andExpect(status().isUnauthorized());
    login(PASSWORD, address).andExpect(status().isTooManyRequests());
  }

  private ResultActions login(String password, String remoteAddress) throws Exception {
    return mockMvc.perform(post("/auth/login").contentType(MediaType.APPLICATION_JSON)
        .content(jsonMapper.writeValueAsString(new LoginRequest(email, password)))
        .with(request -> {
          request.setRemoteAddr(remoteAddress);
          return request;
        }));
  }
}

package com.myshortlink.admin.common.biz.user;

import jakarta.servlet.FilterChain;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

class UserTransmitFilterTest {

    private final UserTransmitFilter filter = new UserTransmitFilter();

    @Test
    void populatesAndCleansUpUserContextFromHeaders() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("username", "alice");
        request.addHeader("userId", "1001");
        request.addHeader("realName", URLEncoder.encode("张三", StandardCharsets.UTF_8));
        MockHttpServletResponse response = new MockHttpServletResponse();

        AtomicReference<String> observedUserId = new AtomicReference<>();
        AtomicReference<String> observedUsername = new AtomicReference<>();
        AtomicReference<String> observedRealName = new AtomicReference<>();

        FilterChain chain = (req, res) -> {
            observedUserId.set(UserContext.getUserId());
            observedUsername.set(UserContext.getUsername());
            observedRealName.set(UserContext.getRealName());
        };

        filter.doFilter(request, response, chain);

        assertThat(observedUserId.get()).isEqualTo("1001");
        assertThat(observedUsername.get()).isEqualTo("alice");
        assertThat(observedRealName.get()).isEqualTo("张三");
        assertThat(UserContext.getUsername()).isNull();
    }

    @Test
    void leavesContextEmptyWhenUsernameHeaderMissing() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest();
        MockHttpServletResponse response = new MockHttpServletResponse();

        AtomicReference<String> observedUsername = new AtomicReference<>("initial");
        FilterChain chain = (req, res) -> observedUsername.set(UserContext.getUsername());

        filter.doFilter(request, response, chain);

        assertThat(observedUsername.get()).isNull();
        assertThat(UserContext.getUsername()).isNull();
    }
}

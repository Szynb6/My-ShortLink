package com.myshortlink.project.controller;

import com.myshortlink.project.common.result.Result;
import com.myshortlink.project.dao.mapper.ShortLinkMapper;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class ShortLinkGroupCountControllerTest {

    private final ShortLinkMapper shortLinkMapper = mock(ShortLinkMapper.class);
    private final ShortLinkGroupCountController controller = new ShortLinkGroupCountController(shortLinkMapper);

    @Test
    void returnsNonDeletedCountForValidGid() {
        when(shortLinkMapper.countNonDeletedByGid("Ab1234")).thenReturn(3L);

        Result<Long> result = controller.countNonDeletedByGid("Ab1234");

        assertThat(result.isSuccess()).isTrue();
        assertThat(result.getData()).isEqualTo(3L);
        verify(shortLinkMapper).countNonDeletedByGid("Ab1234");
    }

    @Test
    void rejectsInvalidGid() {
        assertThatThrownBy(() -> controller.countNonDeletedByGid("bad-gid!"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Invalid group ID");
        verifyNoInteractions(shortLinkMapper);
    }
}

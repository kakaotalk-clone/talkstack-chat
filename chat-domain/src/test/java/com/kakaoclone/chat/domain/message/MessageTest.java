package com.kakaoclone.chat.domain.message;

import com.kakaoclone.common.error.BusinessException;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class MessageTest {

    private static Message text(String content) {
        return Message.create(42L, 1L, 7L, MessageType.TEXT, content, null, "uuid-1");
    }

    @Test
    void 미리보기는_줄바꿈을_공백으로_바꾼다() {
        Message message = text("안녕하세요\n반갑습니다");

        assertThat(message.preview()).isEqualTo("안녕하세요 반갑습니다");
    }

    @Test
    void 미리보기는_200자에서_잘린다() {
        Message message = text("가".repeat(300));

        assertThat(message.preview()).hasSize(Message.PREVIEW_MAX);
    }

    @Test
    void 이미지_메시지의_미리보기는_사진이다() {
        Message message = Message.create(42L, 1L, 7L, MessageType.IMAGE, null,
                "{\"key\":\"a.jpg\"}", "uuid-1");

        assertThat(message.preview()).isEqualTo("사진");
    }

    @Test
    void 텍스트_메시지의_내용은_비어_있을_수_없다() {
        assertThatThrownBy(() -> text("   "))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("비어 있습니다");
    }

    @Test
    void 텍스트는_5000자를_넘을_수_없다() {
        assertThatThrownBy(() -> text("가".repeat(Message.CONTENT_MAX + 1)))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("5000자");
    }

    @Test
    void clientMessageId_없이는_만들_수_없다() {
        assertThatThrownBy(() ->
                Message.create(42L, 1L, 7L, MessageType.TEXT, "안녕", null, null))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("clientMessageId");
    }

    @Test
    void seq_는_1_이상이어야_한다() {
        assertThatThrownBy(() ->
                Message.create(42L, 0L, 7L, MessageType.TEXT, "안녕", null, "uuid-1"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("seq");
    }
}

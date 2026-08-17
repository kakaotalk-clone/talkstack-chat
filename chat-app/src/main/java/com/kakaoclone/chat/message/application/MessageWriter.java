package com.kakaoclone.chat.message.application;

import com.kakaoclone.chat.domain.message.Message;
import com.kakaoclone.chat.domain.message.MessageRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * DB 쓰기만 담당하는 얇은 경계.
 *
 * <p>{@code MessageCommandService} 와 분리한 이유는 <b>트랜잭션 범위를 물리적으로
 * 좁히기 위해서</b>입니다. 같은 클래스 안에 두고 {@code @Transactional} 메서드를
 * self-invocation 하면 프록시를 타지 않아 트랜잭션이 아예 걸리지 않습니다.
 * 별도 빈으로 두면 그 함정도 함께 사라집니다.
 */
@Component
@RequiredArgsConstructor
public class MessageWriter {

    private final MessageRepository messageRepository;

    /** 3ms 안에 끝나야 하는 구간. 여기에 외부 호출을 절대 넣지 마세요 */
    @Transactional
    public Message write(Message message) {
        return messageRepository.save(message);
    }
}

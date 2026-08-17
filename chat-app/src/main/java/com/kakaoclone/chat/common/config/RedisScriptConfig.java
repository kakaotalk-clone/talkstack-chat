package com.kakaoclone.chat.common.config;

import com.kakaoclone.common.redis.LuaScripts;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.data.redis.core.script.RedisScript;

/**
 * common-java 가 제공하는 Lua 원문을 Spring 의 {@link RedisScript} 로 감쌉니다.
 *
 * <p>common-java 는 WebFlux(gateway) 와도 공유하므로 Spring 에 의존하지 않습니다.
 * 그래서 감싸는 일은 각 서비스가 합니다.
 *
 * <p>{@code DefaultRedisScript} 는 SHA1 을 캐시해 {@code EVALSHA} 로 실행하므로
 * 매번 스크립트 본문을 보내지 않습니다.
 */
@Configuration
public class RedisScriptConfig {

    @Bean
    public RedisScript<Long> seqAllocateScript() {
        return new DefaultRedisScript<>(LuaScripts.SEQ_ALLOCATE, Long.class);
    }

    @Bean
    public RedisScript<Long> markReadScript() {
        return new DefaultRedisScript<>(LuaScripts.MARK_READ, Long.class);
    }
}

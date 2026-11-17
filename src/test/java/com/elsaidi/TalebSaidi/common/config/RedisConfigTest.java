package com.elsaidi.TalebSaidi.common.config;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.serializer.GenericJackson2JsonRedisSerializer;
import org.springframework.data.redis.serializer.StringRedisSerializer;

import static org.assertj.core.api.Assertions.assertThat;

class RedisConfigTest {

    private final RedisConfig redisConfig = new RedisConfig();

    @Test
    @DisplayName("Redis key prefixes should follow platform namespacing standards")
    void redisKeyPrefixes_shouldFollowPlatformStandards() {
        assertThat(RedisConfig.KEY_PREFIX_OTP).isEqualTo("taleb:otp:");
        assertThat(RedisConfig.KEY_PREFIX_SESSION).isEqualTo("taleb:session:");
        assertThat(RedisConfig.KEY_PREFIX_RATE_LIMIT).isEqualTo("taleb:rate:");
        assertThat(RedisConfig.KEY_PREFIX_CACHE).isEqualTo("taleb:cache:");
    }

    @Test
    @DisplayName("RedisTemplate should configure String key serializer and JSON value serializer")
    void redisTemplate_shouldConfigureCorrectSerializers() {
        LettuceConnectionFactory mockConnectionFactory = redisConfig.redisConnectionFactory();
        RedisTemplate<String, Object> template = redisConfig.redisTemplate(mockConnectionFactory);

        assertThat(template).isNotNull();
        assertThat(template.getKeySerializer()).isInstanceOf(StringRedisSerializer.class);
        assertThat(template.getValueSerializer()).isInstanceOf(GenericJackson2JsonRedisSerializer.class);
        assertThat(template.getHashKeySerializer()).isInstanceOf(StringRedisSerializer.class);
        assertThat(template.getHashValueSerializer()).isInstanceOf(GenericJackson2JsonRedisSerializer.class);
    }
}

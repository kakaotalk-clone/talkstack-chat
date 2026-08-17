package com.kakaoclone.chat.domain.shard;

import org.junit.jupiter.api.Test;

import java.util.stream.LongStream;

import static org.assertj.core.api.Assertions.assertThat;

class ShardKeyTest {

    @Test
    void 같은_방은_항상_같은_샤드로_간다() {
        assertThat(ShardKey.of(42L)).isEqualTo(ShardKey.of(42L));
        assertThat(ShardKey.dataSourceKey(42L)).isEqualTo("shard-2");
    }

    @Test
    void 샤드는_0부터_SHARD_COUNT_미만_범위다() {
        LongStream.rangeClosed(1, 1000).forEach(roomId ->
                assertThat(ShardKey.of(roomId))
                        .isBetween(0, ShardKey.SHARD_COUNT - 1));
    }

    @Test
    void 방_id_가_고르게_분산된다() {
        long[] counts = new long[ShardKey.SHARD_COUNT];
        LongStream.rangeClosed(1, 10_000).forEach(roomId -> counts[ShardKey.of(roomId)]++);

        // AUTO_INCREMENT roomId 는 연속이라 모듈로 분산이 완벽합니다
        assertThat(counts).containsOnly(10_000 / ShardKey.SHARD_COUNT);
    }

    @Test
    void 음수_roomId_에도_예외가_나지_않는다() {
        // Math.abs(Long.MIN_VALUE) 는 음수를 반환하는 함정이 있습니다
        assertThat(ShardKey.of(Long.MIN_VALUE)).isBetween(0, ShardKey.SHARD_COUNT - 1);
        assertThat(ShardKey.of(-1L)).isBetween(0, ShardKey.SHARD_COUNT - 1);
    }
}

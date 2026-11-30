package iuh.fit.fashionwebsite.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.serializer.GenericJacksonJsonRedisSerializer;
import org.springframework.data.redis.serializer.StringRedisSerializer;
import tools.jackson.databind.jsontype.BasicPolymorphicTypeValidator;

/**
 * Cấu hình kết nối và cơ chế tuần tự hóa (Serialization) dữ liệu khi lưu trữ vào Redis.
 */
@Configuration
public class RedisConfig {

    /**
     * Khởi tạo Bean RedisTemplate dùng chung cho toàn hệ thống để đọc/ghi dữ liệu dạng Key-Value và Hash.
     */
    @Bean
    public RedisTemplate<String, Object> redisTemplate(RedisConnectionFactory connectionFactory) {
        // Bộ tuần tự hóa JSON: chuyển đổi Object Java <-> chuỗi JSON khi lưu và đọc từ Redis
        GenericJacksonJsonRedisSerializer jsonSerializer = GenericJacksonJsonRedisSerializer.builder()
                // Bật lưu kèm thông tin kiểu dữ liệu (@class) để khi đọc từ Redis có thể ép kiểu về đúng Object ban đầu
                .enableDefaultTyping(
                        // Chỉ định whitelist các package được phép deserialize nhằm chống lỗ hổng bảo mật Deserialization (RCE)
                        BasicPolymorphicTypeValidator.builder()
                                .allowIfSubType("iuh.fit.fashionwebsite") // Các DTO/Entity nội bộ dự án
                                .allowIfSubType("java.util")              // List, Map, Set...
                                .allowIfSubType("java.time")              // LocalDateTime, Instant...
                                .build())
                .build();

        RedisTemplate<String, Object> template = new RedisTemplate<>();
        // Gắn kết nối Redis (host, port, password được Spring tự nạp từ application.properties)
        template.setConnectionFactory(connectionFactory);

        // Key và HashKey dùng StringRedisSerializer để key hiển thị dạng chữ dễ đọc trên Redis (tránh ký tự nhị phân)
        template.setKeySerializer(new StringRedisSerializer());
        template.setHashKeySerializer(new StringRedisSerializer());

        // Value và HashValue dùng JSON Serializer để lưu được mọi đối tượng Java phức tạp
        template.setValueSerializer(jsonSerializer);
        template.setHashValueSerializer(jsonSerializer);

        return template;
    }
}
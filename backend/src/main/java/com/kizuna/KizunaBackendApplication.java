package com.kizuna;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@EnableAsync
@EnableScheduling // thiếu dòng này thì mọi @Scheduled (tự hết hạn yêu cầu, gửi email, nhắc bài...) im lặng không chạy
public class KizunaBackendApplication {

    public static void main(String[] args) {
        SpringApplication.run(KizunaBackendApplication.class, args);
    }

}

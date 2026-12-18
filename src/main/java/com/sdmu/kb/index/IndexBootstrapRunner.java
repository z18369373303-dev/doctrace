package com.sdmu.kb.index;

import com.sdmu.kb.document.IndexService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

/**
 * 启动时从数据库恢复内存向量库，必须早于示例数据导入执行。
 */
@Slf4j
@Component
@Order(1)
@RequiredArgsConstructor
public class IndexBootstrapRunner implements ApplicationRunner {

    private final IndexService indexService;

    @Override
    public void run(ApplicationArguments args) {
        try {
            indexService.loadAllFromDatabase();
        } catch (Exception e) {
            log.error("向量库恢复失败，系统将在文档重新启用时重建索引", e);
        }
    }
}

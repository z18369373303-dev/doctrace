package com.sdmu.kb.chat;
import com.sdmu.kb.auth.*;
import com.sdmu.kb.config.RedisConfig;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.junit.jupiter.api.Test;
import java.time.LocalDate;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import java.util.*;
import static org.mockito.Mockito.*;
import static org.junit.jupiter.api.Assertions.*;
@org.junit.jupiter.api.condition.EnabledIfSystemProperty(named="benchPort", matches="[0-9]+")
class QuotaBurstTest {
@Test void burst() throws Exception {
var conn=new LettuceConnectionFactory("127.0.0.1",Integer.getInteger("benchPort"));conn.afterPropertiesSet();
var pool=Executors.newFixedThreadPool(32);
try{
var template=new RedisConfig().redisTemplate(conn);
var repo=mock(QaRecordRepository.class);
var service=new DailyQuotaService(repo);
var field=DailyQuotaService.class.getDeclaredField("redisTemplate");field.setAccessible(true);field.set(service,template);
int bad=0;
for(long id=-101;id>=-105;id--){
var user=new LoginUser(id,"test","test","",Role.EMPLOYEE,1L,10);
String key="kb:quota:"+id+":"+LocalDate.now();
assertFalse(template.hasKey(key));
var start=new CountDownLatch(1);var ready=new CountDownLatch(32);
var list=new ArrayList<Future<Long>>();
for(int i=0;i<100;i++)list.add(pool.submit(()->{ready.countDown();start.await();return service.consume(user);}));
ready.await(10,TimeUnit.SECONDS);start.countDown();int accepted=0;
for(var f:list)if(f.get(20,TimeUnit.SECONDS)!=null)accepted++;
long ttl=template.getExpire(key);var val=template.opsForValue().get(key);
System.out.printf("BURST id=%d accepted=%d rejected=%d value=%s ttl=%d%n",id,accepted,100-accepted,val,ttl);
if(accepted!=10||ttl<=0||!"10".equals(String.valueOf(val)))bad++;
}
assertEquals(0,bad);verifyNoInteractions(repo);
}finally{pool.shutdownNow();conn.destroy();}
}
}

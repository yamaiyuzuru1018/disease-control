# 疾病防控综合系统

Spring Boot 2 + Vue 2 的教学演示项目，包括社区、物资及申请、疫苗及接种、健康记录、打卡、外出申请、风险上报和健康宣传。默认使用 H2 文件数据库，端口 8099。

```powershell
mvn spring-boot:run
```

需要 JDK 17 和 Maven，启动后访问 http://127.0.0.1:8099。MySQL 可用 `DB_URL`、`DB_USER`、`DB_PASSWORD` 环境变量配置。仅使用虚构演示数据；功能与操作说明见 [设计文档](设计文档.md)。

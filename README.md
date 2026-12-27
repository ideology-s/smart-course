# Smart Course

#### 介绍
软件系统开放实训-智慧课程

#### 软件架构
软件架构说明


#### 首次克隆后恢复本地配置

在项目根目录用 PowerShell 执行以下命令。已有配置的开发环境请跳过，避免覆盖本地设置。

```powershell
Copy-Item backend/config/application-defaults.properties.example backend/src/main/resources/application.properties
Copy-Item backend/docker-compose.yml.example backend/docker-compose.yml
```

- 启动 MySQL 和后端前，在各自的运行环境中设置相同的 `SMART_COURSE_DB_PASSWORD`。使用金仓时另设 `SMART_COURSE_KINGBASE_PASSWORD`。
- 邮件服务默认关闭。如需启用邮件或接入 Dify，可参照 `backend/config/application.properties.example` 在 `backend/config/application.properties` 中填写所需配置，并从 `backend` 目录启动后端。模型直连接口读取 `SILICONFLOW_API_KEY`。
- 本地配置、学生数据脚本和上传文件均不随仓库分发。请勿将密钥写入示例文件。

#### 使用说明

1.  xxxx
2.  xxxx
3.  xxxx

#### 参与贡献

1.  Fork 本仓库
2.  新建 Feat_xxx 分支
3.  提交代码
4.  新建 Pull Request


#### 特技

1.  使用 Readme\_XXX.md 来支持不同的语言，例如 Readme\_en.md, Readme\_zh.md
2.  Gitee 官方博客 [blog.gitee.com](https://blog.gitee.com)
3.  你可以 [https://gitee.com/explore](https://gitee.com/explore) 这个地址来了解 Gitee 上的优秀开源项目
4.  [GVP](https://gitee.com/gvp) 全称是 Gitee 最有价值开源项目，是综合评定出的优秀开源项目
5.  Gitee 官方提供的使用手册 [https://gitee.com/help](https://gitee.com/help)
6.  Gitee 封面人物是一档用来展示 Gitee 会员风采的栏目 [https://gitee.com/gitee-stars/](https://gitee.com/gitee-stars/)

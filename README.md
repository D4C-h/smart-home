# 智能家居系统

软件工程课程设计项目。系统面向单个家庭，在浏览器里完成建图、布放家具、控制模拟设备、查看状态和触发场景。家庭管理员可以编辑户型、维护家具模板和配置场景，普通成员可以查看户型、控制设备和执行已配置的场景。

## 功能

| 模块 | 功能 |
| --- | --- |
| 户型与家具 | 二维与三维户型编辑，房间和墙体布置，门窗和窗帘关联，家具库与 JSON/CSV 导入导出，布局保存与恢复 |
| 设备控制 | 模拟开关、亮度、温度和模式，查询确认状态及命令结果，查看空调和冰箱的实际温度与目标温度曲线 |
| 场景策略 | 回家、离家和睡眠场景，动作预演、延时、动态温控、滞回和执行反馈，支持全屋环境模拟及手动接管 |
| 扫地机器人 | 每个户型可放置一台机器人，自定义清扫起点，检查跨房间路线与门口阻挡，支持暂停后原地继续和沿原路归位，二维与三维连续显示移动位置，清扫完成后可手动清除轨迹 |

按房间独立联动、窗帘绑定的批量导入导出校验和全流程性能验收列入本轮收尾。

## 快速启动

### Docker Compose

先启动 Docker，然后在仓库根目录运行以下命令。

```bash
bash start.sh
```

打开 [http://127.0.0.1:8088/](http://127.0.0.1:8088/)。首次启动会在 `.runtime/compose.env` 生成账号密码，使用 `SMART_HOME_ADMIN_PASSWORD` 登录 `admin`，使用 `SMART_HOME_MEMBER_PASSWORD` 登录 `member`。MySQL 数据保存在 Docker 卷中。

- 换端口时运行 `SMART_HOME_PORT=8089 bash start.sh`。
- 用空白户型独立演示时运行 `COMPOSE_PROJECT_NAME=smart-home-empty SMART_HOME_SEED=empty SMART_HOME_PORT=8089 bash start.sh`。空白模式在新数据库首次初始化时生效。
- 停止默认环境时运行 `docker compose --env-file .runtime/compose.env down`。停止空白环境时，在同一命令前加 `COMPOSE_PROJECT_NAME=smart-home-empty`。

### Windows 本地开发

安装 JDK 17 或更高版本、Maven、Node.js 20.19+（20.x）或 22.12+。在仓库根目录用 PowerShell 7 执行以下命令。

```powershell
.\start.ps1
```

打开 [http://127.0.0.1:5173/](http://127.0.0.1:5173/)。`.runtime/accounts.json` 中的 `admin` 和 `member` 字段是对应账号的密码。后端监听 `8080`，前端通过 `/api` 代理访问。脚本会优先使用检测到的本地 MySQL，或使用后端默认的 H2 文件数据库。

## 技术与目录

前端采用 Vue 3、Vite、SVG 和 Three.js。后端采用 Java 17、Spring Boot、Spring MVC 和 MyBatis，通过 Session 登录、HTTP/JSON API 和轮询同步设备状态。Docker 部署使用 MySQL 8。

| 路径 | 内容 |
| --- | --- |
| [frontend/](frontend/) | 户型、设备、场景三个模块，以及公共组件和状态 |
| [backend/](backend/) | REST API、业务服务、户型与机器人逻辑、设备模拟、MyBatis Mapper 及集成测试 |
| [sql/](sql/) | 建表脚本、演示户型和家具模板，由 Maven 打包进后端 JAR |
| [docs/](docs/) | 当前分工表、可行性报告、需求规格说明书和架构图 |
| [docker-compose.yml](docker-compose.yml) | 前端、后端和 MySQL 的编排 |
| [start.sh](start.sh)、[start.ps1](start.ps1) | Docker 和 Windows 本地启动入口 |

## 构建与测试

在仓库根目录运行以下命令。后端集成测试需要 Python 3 和 JDK，会使用独立的临时数据库。

```text
mvn -f backend/pom.xml clean package
python backend/tests/check_system.py
npm --prefix frontend ci
npm --prefix frontend run build
```

## 成员与分工

| 成员 | 职责 | 开发分支 |
| --- | --- | --- |
| **韩磊**（组长 A） | 总体框架、登录权限、公共 API、MyBatis、运行环境、评审合并和系统联调 | `main` |
| **杨翼逍**（组员 B） | 空间建模、物品与家具管理、二维和三维编辑、机器人（F1～F3、E2） | `feature/space` |
| **陈曦**（组员 C） | 设备模拟、控制与状态同步、命令回执、温度历史（F4） | `feature/devices` |
| **徐涵家**（组员 D） | 一键场景、动态温控、环境模拟和自动规则（F5、E1） | `feature/scenes` |

各组员负责对应模块的界面、服务端和测试，组长负责合并。详细职责见[选题报告与分工表](docs/智能家居系统选题报告与分工表.docx)。


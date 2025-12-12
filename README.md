# static-chain-analysis-web

## 快速开始

1. 创建数据表（**建议使用包含链路表的最新版 DDL**）：
   - `static-chain-analysis-admin/src/main/resources/mybatis/ddl/Analysis.sql`

2. 修改 application 配置，参考 `static-chain-analysis-admin/src/main/resources/application-dev.yml`

3. 打包并运行 `static-chain-analysis-admin-1.0-SNAPSHOT.jar`

4. 网页默认运行在 8089 端口：`http://localhost:8089`

## 调用链路（ChainLink）说明

- **数据表**
  - `analysis_chain_link`：一条“改动接口 → 受影响接口”的链路元信息（按 `task_id` 归档）
  - `analysis_chain_node`：链路上的节点（含 `node_type` 与 `sequence_num`）
  - `analysis_chain_edge`：节点之间的有向边（调用关系）

- **后端接口**
  - `POST /report/chainLinks?taskId=<任务ID>`：返回某次分析任务的链路列表（包含 link/nodes/edges）

- **前端页面**
  - 路由：`/#/chainLink`
  - 支持 query 参数自动查询：`/#/chainLink?taskId=<任务ID>`

## 前端打包部署

前端代码在 `website/static-chain-analysis-web/` 目录下。

### 手动部署

```bash
# 1. 进入前端目录
cd website/static-chain-analysis-web

# 2. 安装依赖（首次需要）
npm install

# 3. 打包
npm run build

# 4. 复制打包文件到 admin 模块
cd ../..
cp -r website/static-chain-analysis-web/dist/* static-chain-analysis-admin/src/main/resources/static/
```

### 使用自动化脚本

```bash
# 在项目根目录执行
./deploy-frontend.sh
```

脚本会自动完成：

- 检查并安装依赖
- 打包前端项目
- 清理旧的静态文件
- 复制新的静态文件到 admin 模块

## 注意事项

- 所有分析的代码会 clone 并保存在 `tmp/` 目录下
- 关于凭证：如果项目的 git url 是 http 格式，则会使用 [username-password] 凭证拉取；如果是 ssh 链接（比如 `git@github.com:xxxxxx`）则必须使用公钥+私钥拉取代码（注意公钥和私钥都要填）
- 修改前端代码后，需要重新打包并部署到 admin 模块的静态资源目录才能生效

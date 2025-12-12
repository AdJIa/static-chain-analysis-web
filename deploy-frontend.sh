#!/bin/bash

# 前端打包并部署到 admin 模块静态资源目录的脚本

echo "开始打包前端项目..."
cd website/static-chain-analysis-web

# 安装依赖（如果需要）
if [ ! -d "node_modules" ]; then
    echo "检测到缺少 node_modules，开始安装依赖..."
    npm install
fi

# 执行打包
echo "执行构建..."
npm run build

if [ $? -ne 0 ]; then
    echo "构建失败！"
    exit 1
fi

echo "构建成功！"

# 返回项目根目录
cd ../..

# 清理旧的静态文件
echo "清理旧的静态文件..."
rm -rf static-chain-analysis-admin/src/main/resources/static/assets
rm -f static-chain-analysis-admin/src/main/resources/static/index.html

# 复制新文件
echo "复制新的静态文件..."
cp -r website/static-chain-analysis-web/dist/* static-chain-analysis-admin/src/main/resources/static/

echo "部署完成！"
echo "新的静态文件已复制到: static-chain-analysis-admin/src/main/resources/static/"




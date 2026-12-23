# Legado AI TTS 功能说明

## 功能概述

本次更新为 legado 添加了 AI TTS 快速配置功能，支持 OpenAI 和 Azure 的 TTS API，同时优化了阅读排版预设。

## 新增功能

### 1. AI TTS 快速配置

在 HttpTTS 编辑界面的菜单中新增了"AI TTS 预设"选项，提供以下预设：

- **OpenAI TTS**：使用 OpenAI 的 tts-1 模型
- **OpenAI TTS HD**：使用 OpenAI 的 tts-1-hd 高清模型
- **Azure TTS**：使用 Azure 认知服务
- **自定义 API**：手动配置其他 TTS API

#### 使用步骤：

1. 在阅读界面点击"朗读引擎"
2. 点击"+"添加新的在线朗读引擎
3. 点击右上角菜单，选择"AI TTS 预设"
4. 选择你要使用的 TTS 服务
5. 输入你的 API Key
6. 保存配置

#### 注意事项：

- OpenAI TTS 需要有效的 OpenAI API Key
- Azure TTS 需要 Azure 认知服务订阅密钥
- Azure TTS 的默认区域是 East US，如需更改请手动修改 URL

### 2. 阅读排版优化

新增了两个参考 koodo-reader 设计的阅读预设：

- **Koodo 舒适**：适合日常阅读，行距 16，段距 8，边距 24
- **Koodo 护眼**：护眼配色，行距 18，段距 10，边距 26

#### 使用步骤：

1. 在阅读界面点击"阅读样式"
2. 选择"Koodo 舒适"或"Koodo 护眼"预设
3. 如需微调，可点击"更多设置"进行自定义

## 技术细节

### URL 格式说明

legado 的 HttpTTS 支持通过 URL+JSON 选项的方式配置请求：

```
https://api.example.com/tts,{"method":"POST","body":"...","headers":{...}}
```

其中：
- `method`：请求方法（GET/POST）
- `body`：请求体（POST 时使用）
- `headers`：请求头

### 变量替换

在请求体中可以使用以下变量：
- `{{speakText}}`：要朗读的文本
- `{{speakSpeed}}`：朗读速度（0-100）

## 已修改文件

1. `app/src/main/java/io/legado/app/ui/book/read/config/HttpTtsEditDialog.kt`
   - 添加了 AI TTS 预设选择功能
   - 添加了 OpenAI/Azure 配置模板

2. `app/src/main/res/menu/speak_engine_edit.xml`
   - 添加了"AI TTS 预设"菜单项

3. `app/src/main/res/values/strings.xml`
   - 添加了英文字符串资源

4. `app/src/main/res/values-zh/strings.xml`
   - 添加了中文字符串资源

5. `app/src/main/assets/defaultData/readConfig.json`
   - 添加了"Koodo 舒适"和"Koodo 护眼"两个新预设

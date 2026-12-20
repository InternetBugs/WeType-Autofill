<h1 align="center">WeType-Autofill</h1>

<p align="center">
  让<strong>微信输入法</strong>支持 Android 原生自动填充的 LSPosed 模块<br>
  在候选栏点一下账号，密码管理器即可填入用户名和密码。
</p>

<p align="center">
  <a href="https://github.com/InternetBugs/WeType-Autofill/releases/latest">下载发布版</a>　·　<a href="#安装与启用">安装与启用</a>　·　<a href="#使用说明">使用说明</a>　·　<a href="#兼容性">兼容性</a>　·　<a href="#从源码构建">从源码构建</a>　·　<a href="https://github.com/InternetBugs/WeType-Autofill/issues">反馈问题</a>
</p>

<p align="center">
  <a href="docs/screenshots/light.png"><img src="docs/screenshots/light.png" width="37%" alt="浅色模式下，微信输入法候选栏并排显示两个邮箱账号"></a>
  &nbsp;&nbsp;
  <a href="docs/screenshots/dark.png"><img src="docs/screenshots/dark.png" width="37%" alt="深色模式下，首个邮箱账号旁显示「全部账号」按钮"></a>
</p>

<p align="center">
  <sub>浅色与深色键盘 · 账号建议与候选词共用一行，不改变键盘高度</sub>
</p>

<details>
<summary><strong>查看账号列表、拼音选词和填充结果</strong></summary>

| 全部账号 | 输入拼音 | 点选账号 |
| :---: | :---: | :---: |
| [![「选择账号」面板列出四个邮箱账号](docs/screenshots/picker.png)](docs/screenshots/picker.png) | [![输入拼音 nihao 后，候选栏首项变为「你好」](docs/screenshots/pinyin.png)](docs/screenshots/pinyin.png) | [![登录页已填入第二个邮箱账号，密码以圆点遮盖](docs/screenshots/filled.png)](docs/screenshots/filled.png) |
| 上下滑动查看匹配的账号 | 候选栏自动切回中文选词 | 系统填入账号和密码 |

</details>

## 安装与启用

需要 **Android 11 或更高版本**、**LSPosed 2.0.1 或更高版本**，以及支持 [Android 内联自动填充](https://developer.android.com/identity/autofill/ime-autofill?hl=zh-cn) 的密码管理器。

> [!NOTE]
> 如果装过旧版 `dev.wetypeinline`，请先在 LSPosed 中停用。新包 `io.github.internetbugs.wetype_autofill` 会作为独立应用安装，需要重新启用并勾选作用域。

1. 从 [Releases](https://github.com/InternetBugs/WeType-Autofill/releases/latest) 下载安装 APK（或自行[从源码构建](#从源码构建)），在 LSPosed 中启用 **微信输入法自动填充**。
2. 勾选 **系统框架** 和 **微信输入法**（`com.tencent.wetype`）两个作用域，重启设备。
3. 在系统设置中搜索「自动填充」，选好密码管理器，并将微信输入法设为当前键盘。
4. 打开已保存账号的应用并点击登录框，在候选栏点选账号即可填充。

## 使用说明

### 候选栏与全部账号

- **直接填充与横向滑动**：只有 1 或 2 个账号时，在候选栏直接点选即可。候选框按账号实际宽度展开，一行放不下时可左右滑动整排候选框。
- **全部账号面板**：匹配到 3 个及以上账号时，首个账号旁会出现「全部账号」按钮，点开后可上下滑动查看全部条目。
- **精简显示**：密码管理器将域名和账号分开提供时，候选栏和账号列表优先只显示账号；用户名为空时保留条目名称。
- **密码库入口**：Bitwarden 提供的「我的密码库」入口会保留在候选栏右侧（向左滑动可见）和「全部账号」列表末尾；密码库上锁时，点击密码管理器提供的解锁提示即可。

### 密码库后台保活

选用微信输入法后，模块会维持系统与当前自动填充服务的连接，收起键盘后仍保持有效；切换输入法或关闭自动填充时会断开，更换密码管理器后会跟随新服务。

这能减少密码管理器被系统回收的情况，密码库仍按你设定的时间上锁。HyperOS 等系统的后台限制仍可能影响重连。

### 适配 WeType UI Enhanced

如果同时启用了 [WeType UI Enhanced](https://modules.lsposed.org/module/com.xposed.wetypehook/)，候选栏和「全部账号」面板会自动适配其外观设置：

- 面板直接透出模块渲染的背景材质（通用模糊、HyperOS 磨砂/液态玻璃、ColorOS 质感视效及自定义底色）与顶部圆角。
- 账号卡片跟随当前浅/深色模式的按键颜色、透明度与圆角半径（ColorOS 质感描边开启时同步绘制边缘光效），关闭按钮跟随工具栏按钮透明度。
- 未启用或处于悬浮键盘模式时，保持微信输入法原生外观。

## 兼容性

以上截图来自 **Android 15 模拟器**，使用微信输入法 **4.0.2** 和 LSPosed **2.2.2**，测试环境为本地自动填充服务与虚构账号。第三方密码管理器及 WeType UI Enhanced 在真机上的实际表现仍有待进一步验证，欢迎通过 [Issues](https://github.com/InternetBugs/WeType-Autofill/issues) 反馈。

<details>
<summary><strong>常见问题排查</strong></summary>

- **所有应用都没有建议**：检查 LSPosed 中是否同时勾选了「系统框架」和「微信输入法」并重启设备；再确认系统自动填充服务及密码管理器的键盘内联建议开关已开启。
- **个别应用没有建议**：确认密码管理器中存在匹配条目，且目标输入框支持 Android 自动填充。
- **输入拼音时建议消失**：微信输入法会优先展示拼音候选词。结束选词后，可先切到其他输入框再点回登录框。

</details>

<details>
<summary><strong>为什么要勾选系统框架和微信输入法？</strong></summary>

| 作用域 | 模块做了什么 |
| --- | --- |
| 系统框架 | 为微信输入法开启内联建议支持，选择账号显示样式，并维持与自动填充服务的后台连接。 |
| 微信输入法 | 向系统请求最多 20 条内联建议，按密码管理器实际返回的内容展示。 |

密码管理器负责匹配账号，点选建议后由 Android 负责填入表单。模块仅展示系统提供的建议视图，不读取也不保存密码。

</details>

## 从源码构建

准备 JDK 17 和 Android SDK Platform 36，在仓库根目录运行 Gradle Wrapper：

```powershell
# Windows PowerShell
.\gradlew.bat assembleDebug
```

```bash
# macOS / Linux
./gradlew assembleDebug
```

生成的安装包位于 `build/outputs/apk/debug/WeType-Autofill-debug.apk`。

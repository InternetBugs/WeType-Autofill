<h1 align="center">WeType-Autofill</h1>

<p align="center">
  让<strong>微信输入法</strong>支持 Android 原生自动填充的 LSPosed 模块<br>
  在候选栏里点一下账号，密码管理器就能填好用户名和密码。
</p>

<p align="center">
  <a href="#安装与启用">安装与启用</a>　·　<a href="#兼容性">兼容性</a>　·　<a href="#从源码构建">从源码构建</a>　·　<a href="https://github.com/InternetBugs/WeType-Autofill/issues">反馈问题</a>
</p>

<p align="center">
  <a href="docs/screenshots/light.png"><img src="docs/screenshots/light.png" width="34%" alt="浅色键盘，账号建议与剪贴板按钮并排显示在微信输入法候选栏里"></a>
  &nbsp;&nbsp;
  <a href="docs/screenshots/dark.png"><img src="docs/screenshots/dark.png" width="34%" alt="深色键盘，账号建议随键盘切换为深灰色背景和浅色文字"></a>
</p>

<p align="center">
  <sub>浅色与深色键盘 · 账号建议和候选词共用一行，键盘高度不变</sub>
</p>

<details>
<summary><strong>查看横滑选账号、拼音选词和填充结果</strong></summary>

| 左右滑动 | 输入拼音 | 点选账号 |
| :---: | :---: | :---: |
| [![向左滑动候选栏，露出第五个测试账号](docs/screenshots/scroll.png)](docs/screenshots/scroll.png) | [![输入拼音 d 后，候选栏显示“的、都、大”等汉字](docs/screenshots/pinyin.png)](docs/screenshots/pinyin.png) | [![测试表单显示账号和密码均已填入，密码以圆点遮盖](docs/screenshots/filled.png)](docs/screenshots/filled.png) |
| 浏览更多已保存的账号 | 候选栏自动切回中文选词 | 系统填入账号和密码 |

</details>

## 安装与启用

需要 **Android 11 或更高版本**、**LSPosed**，以及支持 [Android 内联自动填充](https://developer.android.com/identity/autofill/ime-autofill?hl=zh-cn) 的密码管理器。

> [!NOTE]
> 如果装过旧版 `dev.wetypeinline`，请先在 LSPosed 中停用它。新包 `io.github.internetbugs.wetype_autofill` 会作为独立应用安装，需要重新启用并选择作用域。

1. 安装[从源码构建](#从源码构建)的 APK，在 LSPosed 中启用 **微信输入法自动填充**。
2. 勾选 **系统框架**（`android`）和 **微信输入法**（`com.tencent.wetype`）两个作用域，重启设备。
3. 在系统设置中搜索「自动填充」，选择你的密码管理器，并将微信输入法设为当前键盘。
4. 打开已保存账号的应用，轻点登录框。看到候选栏里的账号后，点选要使用的那一个。

## 兼容性

以上截图来自 **Android 15 模拟器**，使用微信输入法 **4.0.2** 和 LSPosed **2.2.2**。测试使用本地自动填充服务和虚构账号。第三方密码管理器的兼容性有待验证。

<details>
<summary><strong>候选栏里没有账号建议？</strong></summary>

- **所有应用都没有建议**　检查 LSPosed 的两个作用域，确认重启后模块已生效。再检查系统选中的自动填充服务，以及密码管理器是否开启了键盘内联建议。
- **只有个别应用没有建议**　确认密码管理器里有与该应用匹配的账号，并且登录框支持 Android 自动填充。
- **输入拼音时建议消失**　微信输入法会优先显示候选词。结束选词后，可以切换到另一个输入框，再点回登录框。

</details>

<details>
<summary><strong>为什么要勾选系统框架和微信输入法？</strong></summary>

| 作用域 | 模块做了什么 |
| --- | --- |
| 系统框架 | Android 识别输入法时，为微信输入法开启内联建议支持。 |
| 微信输入法 | 向系统请求建议，把系统返回的视图放进候选栏，最多显示 5 条。 |

密码管理器负责匹配账号。点选建议后，Android 负责填入表单。模块只展示系统提供的建议视图，不读取或保存密码。

</details>

## 从源码构建

准备 JDK 17 和 Android SDK Platform 35，在仓库根目录运行 Gradle Wrapper。

```powershell
# Windows PowerShell
.\gradlew.bat assembleDebug
```

```bash
# macOS / Linux
./gradlew assembleDebug
```

生成的安装包位于 `build/outputs/apk/debug/WeType-Autofill-debug.apk`。

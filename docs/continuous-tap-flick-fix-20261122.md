# 2026-11-22 点点栖：持续摇摆叠加点击甩动修复

- 基线：main @ 9dba5ed16e5a85677e7f5ec8b8f3527a7b861d49（普通版，未修改 GPT 专属分支）。
- 用户复现：同一绑骨的尾巴已开启持续摇摆；点击本该短暂加速甩动，却会先僵住然后瞬间跳位置。
- 根因：`skinForAction` 在点击时把 `idlePlane` 换成 `tapPlane`；`TapNestSpringChain.step` 把这种平面变化当成弹簧重置；画布还会突然将 `shapePreservation` 设为 0，且把 `idleAmplitude + tapAmplitude` 当成网格映射分母，导致点击当下静态位置突变。
- 修复：对共用绑骨、骨链与影响范围的持续+点击/定时柔性动作，保持持续弹簧的活动平面不变，点击冲量直接叠加到持续角度；点击期间沿用保形参数和一致的网格限幅；避免高保形刚体/网格绘制方式在点击边界切换。独立绑骨及旧档仍走旧路径。
- 变更：`TapNestLayerActions.kt`、`LayeredPetPlayer.kt`、`LayeredRigPreview.kt`、`TapNestMotionV2Test.kt`。
- 自动回归：共用绑骨点击前后弹簧持续性、点击波形首末为零、点击中途有附加冲量、预览与悬浮层共用同一限幅逻辑。CI 结果以 GitHub Actions 实际运行情况为准。
- 安全边界：不更改保存格式、骨骼点位、素材、角色数据与旧档；不修改记忆、交互或其他版本。
- 合并/部署：需以 PR 合并及 Actions 构建结果核实；代码提交≠ APK 已安装。

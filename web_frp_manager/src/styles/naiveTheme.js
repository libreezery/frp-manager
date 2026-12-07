/**
 * naive-ui 主题覆盖：把 src/styles/theme.css 的 token 映射到组件库。
 * 改配色时两处同步（CSS 变量给自定义样式用，这里给 naive-ui 组件用）。
 * 数值来源见 theme.css 注释，不要在这里引入新的色值体系。
 */
export const naiveThemeOverrides = {
  common: {
    // 品牌主色（深青蓝）
    primaryColor: "#3f6b83",
    primaryColorHover: "#498098",
    primaryColorPressed: "#2e5265",
    primaryColorSuppl: "#5f98b0",
    // 语义色
    infoColor: "#498098",
    infoColorHover: "#5f98b0",
    infoColorPressed: "#3f6b83",
    successColor: "#2e8b72",
    successColorHover: "#38997f",
    successColorPressed: "#25755f",
    warningColor: "#c08a3e",
    warningColorHover: "#cd9748",
    warningColorPressed: "#a87833",
    errorColor: "#c2566a",
    errorColorHover: "#cd6579",
    errorColorPressed: "#a8485b",
    // 文字
    textColorBase: "#17262c",
    textColor1: "#17262c",
    textColor2: "#5f7080",
    textColor3: "#8a98a6",
    placeholderColor: "#a3aeb9",
    // 背景与描边
    bodyColor: "#f6f4f3",
    cardColor: "#ffffff",
    modalColor: "#ffffff",
    popoverColor: "#ffffff",
    tableColor: "#ffffff",
    inputColor: "#ffffff",
    borderColor: "#e6eaee",
    dividerColor: "#eef1f4",
    hoverColor: "rgba(63, 107, 131, 0.06)",
    // 形态
    borderRadius: "10px",
    borderRadiusSmall: "8px",
    fontFamily:
      '"Inter", "PingFang SC", "HarmonyOS Sans SC", "Microsoft YaHei", "Segoe UI", system-ui, -apple-system, sans-serif',
    fontSize: "14px",
    fontSizeSmall: "13px",
    fontSizeMedium: "14px",
    fontSizeLarge: "15px",
    heightSmall: "30px",
    heightMedium: "38px",
    heightLarge: "42px",
    boxShadow1: "0 1px 2px rgba(19, 34, 41, 0.05), 0 2px 8px -4px rgba(19, 34, 41, 0.12)",
    boxShadow2: "0 2px 4px rgba(19, 34, 41, 0.04), 0 10px 24px -14px rgba(19, 34, 41, 0.22)",
    boxShadow3: "0 4px 8px rgba(19, 34, 41, 0.05), 0 24px 48px -24px rgba(19, 34, 41, 0.3)",
  },
  Card: {
    borderRadius: "16px",
    borderColor: "#e6eaee",
    color: "#ffffff",
  },
  Button: {
    fontWeight: "500",
    fontWeightStrong: "600",
    borderRadiusMedium: "10px",
    borderRadiusLarge: "12px",
  },
  Input: {
    borderRadius: "10px",
    border: "1px solid #d9dee4",
    borderHover: "1px solid #498098",
    borderFocus: "1px solid #3f6b83",
    boxShadowFocus: "0 0 0 2px rgba(63, 107, 131, 0.16)",
  },
  DataTable: {
    thColor: "#fafbfc",
    thTextColor: "#5f7080",
    thFontWeight: "600",
    tdColorHover: "#f6f9fa",
    borderColor: "#eef1f4",
    borderRadius: "12px",
  },
  Menu: {
    itemColorActive: "rgba(63, 107, 131, 0.1)",
    itemColorActiveHover: "rgba(63, 107, 131, 0.14)",
    itemTextColorActive: "#2e5265",
    itemTextColorActiveHover: "#2e5265",
    itemIconColorActive: "#3f6b83",
    borderRadius: "10px",
  },
  Tag: {
    borderRadius: "8px",
  },
  Alert: {
    borderRadius: "12px",
  },
  Form: {
    labelFontWeight: "500",
    labelTextColor: "#2b4048",
  },
  Descriptions: {
    thColor: "#fafbfc",
  },
  Tabs: {
    tabTextColorActiveLine: "#2e5265",
    barColor: "#3f6b83",
  },
};

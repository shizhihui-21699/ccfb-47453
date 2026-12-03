package com.lifting.domain;

/**
 * 方案校核采用的策略阈值。默认值取自行业通行做法，并允许在代码/数据中按公司制度调整。
 * 注意：这些是方案助手的推荐控制值，不是厂家性能表值；最终以规范、厂家文件和企业制度为准。
 */
public final class Policy {

    private Policy() {
    }

    /** 重力加速度 m/s²（吨力换算 kN 时 1 t ≈ 9.81 kN）。 */
    public static final double G = 9.81;

    /** 单机吊装额定起重量负荷率控制上限（企业通常取 0.85~0.95，本系统默认 0.90）。 */
    public static final double SINGLE_LOAD_RATIO_LIMIT = 0.90;

    /**
     * 双机（多机）抬吊每台吊车负荷率更严的上限：0.80。
     * 依据 GB 6067.1《起重机械安全规程》：两台或多台起重机吊运同一重物时，
     * 各台起重机所承受的载荷均不得超过各自额定起重量的 80%，并应保持同步。
     */
    public static final double TANDEM_LOAD_RATIO_LIMIT = 0.80;

    /** 吊索夹角（两支索在吊钩处的夹角）建议上限：60°（工程优选，受力与高度兼顾）。 */
    public static final double SLING_ANGLE_RECOMMENDED_MAX_DEG = 60.0;

    /** 吊索夹角硬性限值：90°（超过即判不合格；越大单肢受力显著增大）。 */
    public static final double SLING_ANGLE_HARD_MAX_DEG = 90.0;

    /** 索具/吊肢利用率预警线（相对单肢额定载荷 WLL）。 */
    public static final double SLING_UTIL_WARN = 0.90;

    /** 地基承载力利用率预警线。 */
    public static final double GROUND_UTIL_WARN = 0.90;

    /** 吊装动力系数（支腿反力计算时对吊重部分放大）。 */
    public static final double DYNAMIC_FACTOR = 1.10;

    /** 吊装时设备底部越过就位点/障碍的最小安全余量 m。 */
    public static final double LIFT_CLEARANCE_M = 0.5;

    /** 吊钩组（含滑轮组）近似高度 m，用于臂头所需高度估算。 */
    public static final double HOOK_BLOCK_HEIGHT_M = 1.5;

    /** 臂架中心线到障碍物的水平走廊半宽余量 m（臂宽 + 安全距离的简化取值）。 */
    public static final double BOOM_CORRIDOR_HALF_WIDTH_M = 1.2;

    /** 臂架与障碍物之间要求的最小垂直净空 m。 */
    public static final double BOOM_VERTICAL_CLEARANCE_M = 1.0;

    /** 双机抬吊同步控制要求（写入方案）。 */
    public static final java.util.List<String> TANDEM_SYNC_REQUIREMENTS = java.util.List.of(
            "双机起升、下降及变幅动作必须同步，两机吊钩高度差控制在 ±50mm 以内，升降速度一致",
            "设统一指挥信号（对讲机 + 手势备用），两机司机只服从同一指挥，动作前鸣铃示警",
            "严格按计算分配载荷：A车承担约 " + Math.round(0.45 * 100) + "%、B车承担约 " + Math.round(0.55 * 100)
                    + "%（实际以重心与吊点杠杆计算为准），任一台负荷率不得超过额定起重量的 80%",
            "吊索保持垂直受力，严禁斜拉；起吊前进行离地 200~300mm 试吊，检查制动、索具、支腿沉降与两车同步性",
            "作业过程中连续观测支腿垫板沉降和地基变形，发现异常立即落钩",
            "风速达到 10.8m/s（六级）及以上、雷雨、大雾能见度不足时停止作业"
    );

    /** 所有方案通用安全措施。 */
    public static final java.util.List<String> GENERAL_SAFETY_REQUIREMENTS = java.util.List.of(
            "作业区设置硬质警戒和警示标志，非作业人员严禁进入回转半径范围",
            "吊车按性能表规定工况（臂长、半径、配重、支腿全伸）作业，严禁超载、超半径",
            "支腿全部伸出并垫好垫板/路基箱，垫板面积经地基承载力验算合格",
            "作业前核对设备重量、重心、吊点与索具合格证，索具在检验有效期内",
            "特种作业人员（司机、信号工、司索工）持证上岗，技术负责人到场确认",
            "编制专项方案并经技术负责人审批；超过一定规模的危大工程按规定组织专家论证"
    );
}

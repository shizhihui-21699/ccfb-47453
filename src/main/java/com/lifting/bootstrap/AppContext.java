package com.lifting.bootstrap;

import com.lifting.agent.LiftingAssistantAgent;
import com.lifting.agent.ModelBrain;
import com.lifting.agent.ToolRegistry;
import com.lifting.agent.tools.CraneCapacityTool;
import com.lifting.agent.tools.GroundBearingCheckTool;
import com.lifting.agent.tools.ParseDictationTool;
import com.lifting.agent.tools.RecommendPlanTool;
import com.lifting.agent.tools.SiteObstacleCheckTool;
import com.lifting.agent.tools.SlingCheckTool;
import com.lifting.data.DataLoader;
import com.lifting.domain.EquipmentCatalog;
import com.lifting.engine.PlanRecommender;
import com.lifting.plan.PlanService;

import java.nio.file.Path;

/**
 * 应用装配：加载本地设备数据，注册全部工具，组装 Agent 循环与方案审批服务。
 * CLI、Web 服务器、测试共用同一上下文，保证演示与评测路径一致。
 */
public class AppContext {

    public final Path home;
    public final EquipmentCatalog catalog;
    public final ToolRegistry registry;
    public final PlanRecommender recommender;
    public LiftingAssistantAgent agent;
    public final PlanService plans;

    public AppContext(Path home) {
        this(home, null);
    }

    public AppContext(Path home, ModelBrain primaryBrain) {
        this.home = home;
        this.catalog = DataLoader.loadCatalog();
        this.recommender = new PlanRecommender(catalog);
        this.registry = new ToolRegistry()
                .register(new ParseDictationTool())
                .register(new CraneCapacityTool(catalog))
                .register(new SlingCheckTool())
                .register(new GroundBearingCheckTool(catalog))
                .register(new SiteObstacleCheckTool())
                .register(new RecommendPlanTool(recommender));
        this.agent = new LiftingAssistantAgent(registry, primaryBrain);
        this.plans = new PlanService(home);
    }

    /** 默认本地替身上下文（离线、零外部服务）。 */
    public static AppContext local(Path home) {
        return new AppContext(home);
    }
}

package com.lifting.agent;

import java.util.Map;

/**
 * 模型“大脑”抽象：每一步根据当前状态决定调用工具还是给出最终回答。
 * 本地替身 {@link StubModelBrain} 是默认实现；远程大模型实现同样实现该接口，
 * 网络不稳定时由 {@link ResilientBrain} 回退到本地替身。
 */
public interface ModelBrain {

    BrainAction decide(AgentState state) throws ModelUnavailableException;

    /** 模型的一个动作：调用工具或输出最终自然语言回答。 */
    sealed interface BrainAction permits BrainAction.ToolCall, BrainAction.FinalAnswer {

        record ToolCall(String tool, Map<String, Object> args) implements BrainAction {
        }

        record FinalAnswer(String text) implements BrainAction {
        }
    }

    /** 远程模型不可用（网络/超时/鉴权/响应异常）时抛出，触发本地替身回退。 */
    class ModelUnavailableException extends Exception {
        public ModelUnavailableException(String message, Throwable cause) {
            super(message, cause);
        }
    }
}

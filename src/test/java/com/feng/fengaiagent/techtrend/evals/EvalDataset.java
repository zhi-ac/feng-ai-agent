package com.feng.fengaiagent.techtrend.evals;

import com.feng.fengaiagent.techtrend.model.Topic;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/**
 * 评测数据集：一批标注候选 + 评测时使用的主题清单
 * <p>
 * 主题随数据集固定（不用运行时用户配置），否则用户改了主题，指标就不可比了。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class EvalDataset {

    /** 数据集名字，例如 dataset-v1 */
    private String name;

    /** 候选抓取时间，仅作记录 */
    private String capturedAt;

    /** 评测时喂给模型的主题（名称 + 归属说明），固定随数据集 */
    private List<Topic> topics;

    /** 标注候选 */
    private List<EvalCase> cases;
}

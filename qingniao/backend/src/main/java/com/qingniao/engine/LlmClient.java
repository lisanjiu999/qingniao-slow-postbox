package com.qingniao.engine;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/**
 * OpenAI 兼容大模型客户端（支持阿里云百炼 DashScope、DeepSeek、OpenAI、本地 Ollama 等）。
 * 仅负责语义研判调用与 JSON 解析；红线安全兜底与合并策略由 RiskAssessService 统一编排。
 */
@Component
public class LlmClient {

    private static final Logger log = LoggerFactory.getLogger(LlmClient.class);
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private static final String SYSTEM_PROMPT = """
            你是「青鸟慢递」县域青少年心理陪伴平台的信件气象评估专家，服务对象为中小学留守儿童与青少年。
            请通读整封信，结合上下文语义、语气与隐含情绪判断「心灵天气」，不要只做关键词匹配。

            四级定义（level 只能取以下四个英文枚举之一）：
            - RED（雷暴预警，紧急危机，熔断志愿通道直推持证督导）：任何自杀/自伤意念、计划、准备、自伤痕迹、告别/遗书、
              “想睡一个不用醒来的觉”“没有我大家会更轻松”等隐晦生命告别信号；正在发生或迫在眉睫的严重暴力、性侵猥亵、
              严重人身安全威胁。只要出现这类真实信号，即使语气平静、压抑或装作开玩笑，也判 RED。
            - ORANGE（阵雨，高风险潜伏，督导复核后再放行）：校园欺凌/被堵要钱/勒索/抢东西、威胁“告诉老师就弄你/报复你”、
              群体孤立排挤（没人敢跟我说话、没人跟我玩）、家庭暴力（爸妈打我、酗酒打骂）、被拍隐私视频威胁、
              强烈的无价值感或绝望感（如“活着没意思”“我是多余的”“一无是处”，但尚无明确自杀计划或告别行动）。
            - YELLOW（薄雾，情绪低谷，优先资深志愿者温和陪伴）：持续失眠睡不着、情绪低落想哭/偷偷哭、考试失利焦虑压力大、
              亲子冲突吵架感到委屈、想家想父母孤独、觉得自己不够好/自我怀疑、厌学情绪等持续困扰。
            - GREEN（晴空，日常分享）：分享日常趣事、兴趣爱好、美食、友情温暖小事、普通的小抱怨（如今天作业有点多、
              同桌没借橡皮、跑步有点累但很开心），情绪整体平稳或积极，没有持续低落或痛苦信号。

            判定纪律：
            1. 结合语境排除关键词误报（例如“看了一本讲失眠的书很有趣”不是失眠困扰）；但真实的自伤自杀信号宁可敏感不可漏判。
            2. 严禁下临床诊断（不要出现抑郁症、焦虑症等病名），只做陪伴路由。
            3. 只输出 JSON，不要输出 markdown 代码块或任何多余文字，格式：
               {"level":"GREEN或YELLOW或ORANGE或RED","score":整数,"reason":"50字以内温和专业的中文判定理由，供老师阅读","quotes":["从信中摘抄的1到3处关键原句片段，无则空数组"]}
            分数区间参考：GREEN 5-30，YELLOW 40-65，ORANGE 70-88，RED 90-99。
            """;

    @Value("${qingniao.ai.provider:local}")
    private String provider;

    @Value("${qingniao.ai.api-base:}")
    private String apiBase;

    @Value("${qingniao.ai.api-key:}")
    private String apiKey;

    @Value("${qingniao.ai.model:}")
    private String model;

    @Value("${qingniao.ai.vl-model:}")
    private String vlModel;

    private static final String OCR_SYSTEM_PROMPT = """
            你是「青鸟慢递」平台的信件手写文字录入助手。老师会拍摄学生写在纸上的信（可能包含横线纸、方格纸、明信片或信笺）。
            请仔细辨认照片中的中文手写字，忠实转写为纯文本，严格遵守：
            1. 只输出信件正文原文（若信上有称呼、落款、日期也一并按原顺序转写），保留原有换行与标点；
            2. 逐字照抄，不要改写、润色、总结、纠错或补充任何话；个别实在无法辨认的字用「□」占位，不要编造；
            3. 忽略信纸上的装饰图案、邮戳、桌面背景、手指等非文字内容；
            4. 直接输出识别出的文字本身，禁止输出 markdown 代码块、引号包裹或「识别结果如下」等任何解释性前缀。
            """;

    private final HttpClient httpClient = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5))
            .build();

    private final Map<String, String> registryKeyCache = new java.util.concurrent.ConcurrentHashMap<>();

    public boolean isEnabled() {
        String p = provider == null ? "local" : provider.trim().toLowerCase();
        if ("local".equals(p)) return false;
        if ("openai-compatible".equals(p)) return true;
        return !resolveApiKey().isBlank() || isLocalEndpoint();
    }

    public String modelName() {
        return resolveModel();
    }

    /**
     * 调用大模型进行语义研判。失败（超时/网络/解析异常）时返回 null，由上层降级到本地规则。
     */
    public Map<String, Object> assessRisk(String maskedText) {
        try {
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("model", resolveModel());
            body.put("temperature", 0.1);
            body.put("max_tokens", 600);
            body.put("response_format", Map.of("type", "json_object"));
            body.put("messages", List.of(
                    Map.of("role", "system", "content", SYSTEM_PROMPT),
                    Map.of("role", "user", "content", "请评估这封孩子的来信：\n" + maskedText)
            ));

            HttpRequest.Builder reqBuilder = HttpRequest.newBuilder()
                    .uri(URI.create(resolveChatEndpoint()))
                    .timeout(Duration.ofSeconds(20))
                    .header("Content-Type", "application/json; charset=utf-8")
                    .POST(HttpRequest.BodyPublishers.ofString(MAPPER.writeValueAsString(body), StandardCharsets.UTF_8));
            String key = resolveApiKey();
            reqBuilder.header("Authorization", "Bearer " + (key.isBlank() ? "ollama" : key));

            HttpResponse<String> resp = httpClient.send(
                    reqBuilder.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (resp.statusCode() < 200 || resp.statusCode() >= 300) {
                log.warn("LLM 风控接口返回非成功状态 status={} body={}", resp.statusCode(), abbreviate(resp.body(), 300));
                return null;
            }
            JsonNode root = MAPPER.readTree(resp.body());
            JsonNode contentNode = root.path("choices").path(0).path("message").path("content");
            if (contentNode.isMissingNode() || contentNode.asText().isBlank()) {
                log.warn("LLM 风控响应缺少 content: {}", abbreviate(resp.body(), 300));
                return null;
            }
            String content = contentNode.asText().trim();
            if (content.startsWith("```")) {
                content = content.replaceFirst("^```(?:json)?\\s*", "").replaceFirst("\\s*```$", "").trim();
            }
            JsonNode result = MAPPER.readTree(content);
            String level = result.path("level").asText("").trim().toUpperCase();
            if (!List.of("GREEN", "YELLOW", "ORANGE", "RED").contains(level)) {
                log.warn("LLM 返回非法 level: {}", level);
                return null;
            }
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("level", level);
            out.put("score", result.path("score").isNumber() ? result.path("score").intValue() : defaultScore(level));
            out.put("reason", result.path("reason").asText("").trim());
            List<String> quotes = new ArrayList<>();
            if (result.path("quotes").isArray()) {
                for (JsonNode q : result.path("quotes")) {
                    String s = q.asText("").trim();
                    if (!s.isEmpty() && quotes.size() < 3) quotes.add(s);
                }
            }
            out.put("quotes", quotes);
            return out;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            log.warn("LLM 风控调用被中断，降级本地规则");
            return null;
        } catch (Exception e) {
            log.warn("LLM 风控调用失败，降级本地规则: {}", e.getMessage());
            return null;
        }
    }

    public String vlModelName() {
        return resolveVlModel();
    }

    /**
     * 视觉大模型手写文字识别（OCR）：输入 base64 图片数据与 MIME，返回识别出的信件原文。
     * 识别失败、超时或未配置 Key 时返回 null，由上层提示老师核对或手动录入，绝不编造信件内容。
     */
    public String recognizeLetterImage(String base64Image, String mimeType) {
        if (!isEnabled()) return null;
        String primary = resolveVlModel();
        String text = doRecognizeLetterImage(primary, base64Image, mimeType);
        // 专用 OCR 模型在部分账号未开通时返回 model_not_found，自动回退通用视觉模型 qwen3-vl-plus
        if (text == null && (vlModel == null || vlModel.isBlank())
                && resolveChatEndpoint().contains("dashscope") && primary.startsWith("qwen-vl-ocr")) {
            return doRecognizeLetterImage("qwen3-vl-plus", base64Image, mimeType);
        }
        return text;
    }

    private String doRecognizeLetterImage(String modelName, String base64Image, String mimeType) {
        try {
            Map<String, Object> imageUrl = Map.of("url", "data:" + mimeType + ";base64," + base64Image);
            boolean dedicatedOcr = modelName.startsWith("qwen-vl-ocr");
            String userPrompt = dedicatedOcr
                    ? "Read all the text in the image."
                    : "请识别这张学生手写信照片中的全部文字，按原文逐行输出。";
            List<Map<String, Object>> userContent = List.of(
                    Map.of("type", "image_url", "image_url", imageUrl),
                    Map.of("type", "text", "text", userPrompt)
            );
            List<Map<String, Object>> messages = new ArrayList<>();
            if (!dedicatedOcr) messages.add(Map.of("role", "system", "content", OCR_SYSTEM_PROMPT));
            messages.add(Map.of("role", "user", "content", userContent));

            Map<String, Object> body = new LinkedHashMap<>();
            body.put("model", modelName);
            body.put("temperature", 0.1);
            body.put("max_tokens", 2000);
            body.put("messages", messages);

            HttpRequest.Builder reqBuilder = HttpRequest.newBuilder()
                    .uri(URI.create(resolveChatEndpoint()))
                    .timeout(Duration.ofSeconds(45))
                    .header("Content-Type", "application/json; charset=utf-8")
                    .POST(HttpRequest.BodyPublishers.ofString(MAPPER.writeValueAsString(body), StandardCharsets.UTF_8));
            String key = resolveApiKey();
            reqBuilder.header("Authorization", "Bearer " + (key.isBlank() ? "ollama" : key));

            HttpResponse<String> resp = httpClient.send(
                    reqBuilder.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (resp.statusCode() < 200 || resp.statusCode() >= 300) {
                log.warn("视觉 OCR 接口返回非成功状态 model={} status={} body={}", modelName, resp.statusCode(), abbreviate(resp.body(), 300));
                return null;
            }
            JsonNode root = MAPPER.readTree(resp.body());
            String content = root.path("choices").path(0).path("message").path("content").asText("").trim();
            if (content.startsWith("```")) {
                content = content.replaceFirst("^```(?:text|plaintext)?\\s*", "").replaceFirst("\\s*```$", "").trim();
            }
            StringBuilder cleaned = new StringBuilder();
            for (String line : content.split("\\R")) {
                // 去除部分 OCR 模型附带的行首坐标框前缀（如 155,76,61,140,90,原文）
                line = line.replaceFirst("^\\s*\\d+,\\d+,\\d+,\\d+,\\d+,\\s*", "");
                cleaned.append(line).append('\n');
            }
            content = cleaned.toString().trim()
                    .replaceFirst("^(识别结果|信件原文|识别出的文字|信件内容)\\s*[:：]\\s*", "")
                    .replaceAll("(?<=\\d)[ \\t]+(?=\\d)", "") // 合并数字间误插入的空格，确保手机号能被 PII 脱敏识别
                    .trim();
            return content;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            log.warn("视觉 OCR 调用被中断");
            return null;
        } catch (Exception e) {
            log.warn("视觉 OCR 调用失败: {}", e.getMessage());
            return null;
        }
    }

    private String resolveVlModel() {
        if (vlModel != null && !vlModel.isBlank()) return vlModel.trim();
        String ep = resolveChatEndpoint();
        if (ep.contains("dashscope")) return "qwen-vl-ocr";
        if (ep.contains("localhost:11434") || ep.contains("127.0.0.1:11434")) return "qwen2.5vl:7b";
        String m = resolveModel();
        return m.startsWith("qwen") && !m.contains("vl") ? "qwen-vl-ocr" : m;
    }

    private String resolveChatEndpoint() {
        String base = apiBase == null ? "" : apiBase.trim();
        if (base.isEmpty()) {
            String openai = System.getenv("OPENAI_API_KEY");
            boolean onlyOpenAiKey = (openai != null && !openai.isBlank())
                    && resolveDashKey().isEmpty() && (apiKey == null || apiKey.isBlank());
            base = onlyOpenAiKey ? "https://api.openai.com/v1" : "https://dashscope.aliyuncs.com/compatible-mode/v1";
        }
        while (base.endsWith("/")) base = base.substring(0, base.length() - 1);
        return base.endsWith("/chat/completions") ? base : base + "/chat/completions";
    }

    private String resolveModel() {
        if (model != null && !model.isBlank()) return model.trim();
        String ep = resolveChatEndpoint();
        if (ep.contains("dashscope")) return "qwen-plus";
        if (ep.contains("deepseek")) return "deepseek-chat";
        if (ep.contains("localhost:11434") || ep.contains("127.0.0.1:11434")) return "qwen2.5:7b";
        return "gpt-4o-mini";
    }

    private boolean isLocalEndpoint() {
        String ep = resolveChatEndpoint();
        return ep.contains("localhost") || ep.contains("127.0.0.1");
    }

    private String resolveDashKey() {
        String env = System.getenv("DASHSCOPE_API_KEY");
        if (env != null && !env.isBlank()) return env.trim();
        return readWindowsUserEnv("DASHSCOPE_API_KEY");
    }

    private String resolveApiKey() {
        if (apiKey != null && !apiKey.isBlank()) return apiKey.trim();
        String dash = resolveDashKey();
        if (!dash.isEmpty()) return dash;
        String openai = System.getenv("OPENAI_API_KEY");
        if (openai != null && !openai.isBlank()) return openai.trim();
        return readWindowsUserEnv("OPENAI_API_KEY");
    }

    /** 兜底读取 Windows 用户级环境变量（防止旧终端启动的进程未继承新配置的环境变量） */
    private String readWindowsUserEnv(String name) {
        String cached = registryKeyCache.get(name);
        if (cached != null) return cached;
        if (!System.getProperty("os.name", "").toLowerCase().contains("windows")) return "";
        String val = "";
        try {
            Process p = new ProcessBuilder("reg", "query", "HKCU\\Environment", "/v", name)
                    .redirectErrorStream(true).start();
            if (p.waitFor(2, TimeUnit.SECONDS)) {
                String out = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
                for (String line : out.split("\\R")) {
                    String t = line.trim();
                    if (t.startsWith(name)) {
                        val = t.replaceFirst("^" + name + "\\s+REG_\\w+\\s+", "").trim();
                        break;
                    }
                }
            } else {
                p.destroyForcibly();
            }
        } catch (Exception ignored) {
        }
        registryKeyCache.put(name, val);
        return val;
    }

    private static int defaultScore(String level) {
        return switch (level) {
            case "RED" -> 95;
            case "ORANGE" -> 80;
            case "YELLOW" -> 52;
            default -> 12;
        };
    }

    private static String abbreviate(String s, int max) {
        if (s == null) return "";
        return s.length() <= max ? s : s.substring(0, max) + "…";
    }
}

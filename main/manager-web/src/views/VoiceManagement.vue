<template>
  <div class="welcome">
    <HeaderBar />
    <div class="main-wrapper">
      <div class="content-panel">
        <el-card class="voice-card" shadow="never">
          <div class="voice-scroll">
            <div class="toolbar">
            <h2 class="page-title">{{ $t('voiceManagement.title') }}</h2>
            <div class="toolbar-ops">
              <el-select
                v-model="filterModelId"
                :placeholder="$t('voiceManagement.allProviders')"
                style="width: 260px"
                @change="loadData"
              >
                <el-option :label="$t('voiceManagement.allProviders')" value="" />
                <el-option
                  v-for="model in models"
                  :key="model.id"
                  :label="providerLabel(model)"
                  :value="model.id"
                />
              </el-select>
              <el-input
                v-model="searchQuery"
                :placeholder="$t('voiceManagement.searchPlaceholder')"
                clearable
                style="width: 220px"
                @keyup.enter.native="loadData"
                @clear="loadData"
              />
              <CustomButton icon="el-icon-search" type="confirm" @click="loadData">
                {{ $t('paramManagement.search') }}
              </CustomButton>
            </div>
          </div>

          <div class="voice-help" v-if="models.length > 0">
            <div class="voice-help-title">{{ $t('voiceManagement.voiceCodeHelpTitle') }}</div>
            <div class="voice-help-body">{{ $t('voiceManagement.voiceCodeHelp') }}</div>
          </div>

          <el-table
            v-loading="loading"
            :data="filteredRows"
            style="width: 100%"
            class="data-table"
            header-row-class-name="table-header"
            @selection-change="handleSelectionChange"
          >
            <el-table-column type="selection" width="50" align="center" />
            <el-table-column :label="$t('voiceManagement.provider')" align="center" width="200">
              <template slot-scope="scope">
                <span>{{ providerLabelById(scope.row.ttsModelId) }}</span>
              </template>
            </el-table-column>
            <el-table-column :label="$t('ttsModel.voiceName')" align="center">
              <template slot-scope="scope">
                <span>{{ scope.row.voiceName }}</span>
              </template>
            </el-table-column>
            <el-table-column :label="$t('ttsModel.voiceCode')" align="center">
              <template slot-scope="scope">
                <span>{{ scope.row.voiceCode }}</span>
              </template>
            </el-table-column>
            <el-table-column :label="$t('ttsModel.languageType')" align="center" width="120">
              <template slot-scope="scope">
                <span>{{ scope.row.languageType }}</span>
              </template>
            </el-table-column>
            <el-table-column :label="$t('ttsModel.preview')" align="center" width="160">
              <template slot-scope="scope">
                <AudioPlayer
                  v-if="isValidAudioUrl(scope.row.voiceDemo)"
                  :audioUrl="scope.row.voiceDemo"
                />
              </template>
            </el-table-column>
            <el-table-column :label="$t('ttsModel.remark')" align="center">
              <template slot-scope="scope">
                <span>{{ scope.row.remark }}</span>
              </template>
            </el-table-column>
            <el-table-column :label="$t('ttsModel.operation')" align="center" width="150">
              <template slot-scope="scope">
                <el-button type="text" size="mini" @click="openEdit(scope.row)">
                  {{ $t('ttsModel.edit') }}
                </el-button>
                <el-button type="text" size="mini" @click="deleteRow(scope.row)">
                  {{ $t('ttsModel.delete') }}
                </el-button>
              </template>
            </el-table-column>
          </el-table>
          </div>

          <div class="action-buttons">
            <CustomButton icon="el-icon-plus" size="small" type="add" @click="openAdd">
              {{ $t('ttsModel.add') }}
            </CustomButton>
            <CustomButton
              icon="el-icon-delete"
              size="small"
              type="delete"
              @click="deleteRow(selectedRows)"
            >
              {{ $t('ttsModel.delete') }}
            </CustomButton>
          </div>
        </el-card>
      </div>
    </div>

    <CustomDialog
      :title="dialogTitle"
      :visible.sync="dialogVisible"
      :confirm-loading="saving"
      :footer="true"
      :width="'720px'"
      @confirm="save"
      @cancel="dialogVisible = false"
    >
      <el-form :model="form" label-width="120px">
        <el-form-item :label="$t('voiceManagement.provider')" required>
          <el-select
            v-model="form.ttsModelId"
            style="width: 100%"
            :placeholder="$t('voiceManagement.selectProvider')"
          >
            <el-option
              v-for="model in models"
              :key="model.id"
              :label="providerLabel(model)"
              :value="model.id"
            />
          </el-select>
        </el-form-item>
        <el-form-item :label="$t('ttsModel.voiceName')" required>
          <el-input v-model="form.voiceName" />
        </el-form-item>
        <el-form-item :label="$t('ttsModel.voiceCode')" :required="!formNeedsReference">
          <el-input
            v-model="form.voiceCode"
            :placeholder="formProviderExample || $t('voiceManagement.voiceCodePlaceholder')"
          />
          <div class="form-hint" v-if="formProviderExample">
            {{ $t('voiceManagement.voiceCodeExample') }}{{ formProviderExample }}
          </div>
          <div class="generate-preview-row">
            <el-button
              type="primary"
              size="mini"
              :loading="generating"
              :disabled="!form.ttsModelId || !form.voiceCode"
              @click="generatePreview"
            >
              {{ $t('ttsModel.generateDemo') }}
            </el-button>
            <span class="generate-preview-tip">{{ $t('ttsModel.generateDemoTip') }}</span>
          </div>
        </el-form-item>
        <el-form-item :label="$t('ttsModel.languageType')" required>
          <el-input v-model="form.languageType" />
        </el-form-item>
        <el-form-item :label="$t('ttsModel.preview')">
          <el-input v-model="form.voiceDemo" :placeholder="$t('ttsModel.enterMp3Url')" />
        </el-form-item>
        <el-form-item :label="$t('ttsModel.remark')">
          <el-input v-model="form.remark" :placeholder="$t('ttsModel.enterRemark')" />
        </el-form-item>
        <template v-if="formNeedsReference">
          <el-form-item :label="$t('ttsModel.referenceAudioPath')">
            <el-input v-model="form.referenceAudio" :placeholder="$t('ttsModel.enterReferenceAudio')" />
          </el-form-item>
          <el-form-item :label="$t('ttsModel.referenceText')">
            <el-input v-model="form.referenceText" :placeholder="$t('ttsModel.enterReferenceText')" />
          </el-form-item>
        </template>
        <el-form-item :label="$t('modelConfigDialog.sortOrder')">
          <el-input-number v-model="form.sort" :min="0" />
        </el-form-item>
      </el-form>
    </CustomDialog>
  </div>
</template>

<script>
import Api from "@/apis/api";
import HeaderBar from "@/components/HeaderBar.vue";
import CustomButton from "@/components/CustomButton.vue";
import CustomDialog from "@/components/CustomDialog.vue";
import AudioPlayer from "@/components/AudioPlayer.vue";

const REFERENCE_PROVIDERS = ["fishspeech", "gpt_sovits_v2", "gpt_sovits_v3"];

const PROVIDER_EXAMPLES = {
  edge: "zh-CN-XiaoxiaoNeural、zh-CN-YunxiNeural",
  aliyun: "longcheng_v2、zhixiaobai",
  aliyun_stream: "longcheng_v2、zhixiaobai",
  alibl_stream: "longcheng_v2",
  doubao: "zh_female_wanwanxiaohe_moon_bigtts",
  doubao_v3: "multi_female_tuanzi_v3_uranus_bigtts（仅支持豆包3.0音色）",
  huoshan_double_stream: "zh_female_wanwanxiaohe_moon_bigtts",
  openai: "alloy、echo、nova、shimmer",
  minimax_httpstream: "male-qn-qingse、female-shaonv",
  siliconflow: "FunAudioLLM/CosyVoice2-0.5B:alex",
  tencent: "101001（智瑜）",
  xunfei_stream: "x4_yezi",
  gpt_sovits_v2: "以参考音频与参考文本为准",
  gpt_sovits_v3: "以参考音频与参考文本为准",
  fishspeech: "以参考音频与参考文本为准"
};

function emptyForm() {
  return {
    id: "",
    ttsModelId: "",
    voiceName: "",
    voiceCode: "",
    languageType: "普通话",
    voiceDemo: "",
    remark: "",
    referenceAudio: "",
    referenceText: "",
    sort: 0
  };
}

export default {
  name: "VoiceManagement",
  components: { HeaderBar, CustomButton, CustomDialog, AudioPlayer },
  data() {
    return {
      models: [],
      filterModelId: "",
      rows: [],
      selectedRows: [],
      searchQuery: "",
      loading: false,
      saving: false,
      generating: false,
      dialogVisible: false,
      dialogTitle: "",
      form: emptyForm()
    };
  },
  computed: {
    filteredRows() {
      const keyword = (this.searchQuery || "").toLowerCase();
      return this.rows.filter(row =>
        (row.voiceName || "").toLowerCase().includes(keyword)
      );
    },
    formProviderType() {
      const model = this.models.find(item => item.id === this.form.ttsModelId);
      return model && model.configJson ? model.configJson.type || "" : "";
    },
    formNeedsReference() {
      return REFERENCE_PROVIDERS.includes(this.formProviderType);
    },
    formProviderExample() {
      return PROVIDER_EXAMPLES[this.formProviderType] || "";
    }
  },
  created() {
    this.loadModels();
  },
  methods: {
    providerLabel(model) {
      if (!model) {
        return "";
      }
      const type = model.configJson ? model.configJson.type : "";
      return type ? `${model.modelName}（${type}）` : model.modelName;
    },
    providerLabelById(modelId) {
      return this.providerLabel(this.models.find(item => item.id === modelId));
    },
    providerTypeById(modelId) {
      const model = this.models.find(item => item.id === modelId);
      return model && model.configJson ? model.configJson.type || "" : "";
    },
    loadModels() {
      Api.model.getModelList({ modelType: "TTS", page: 0, limit: 1000 }, ({ data }) => {
        if (!data || data.code !== 0) {
          this.$message.error((data && data.msg) || "获取 TTS 模型失败");
          return;
        }
        this.models = (data.data.list || []).filter(
          model => model.isEnabled === 1 || model.isEnabled === true
        );
        this.loadData();
      });
    },
    fetchVoices(model) {
      return new Promise(resolve => {
        Api.timbre.getVoiceList(
          { ttsModelId: model.id, page: 1, limit: 10000, name: "" },
          res => {
            resolve(res && res.code === 0 ? res.data.list || [] : []);
          }
        );
      });
    },
    async loadData() {
      if (this.models.length === 0) {
        this.rows = [];
        return;
      }
      const targets = this.filterModelId
        ? this.models.filter(model => model.id === this.filterModelId)
        : this.models;
      this.loading = true;
      try {
        const grouped = await Promise.all(targets.map(model => this.fetchVoices(model)));
        const rows = [];
        grouped.forEach((list, index) => {
          const model = targets[index];
          list.forEach(item => {
            rows.push({
              id: item.id || "",
              ttsModelId: item.ttsModelId || model.id,
              voiceCode: item.ttsVoice || "",
              voiceName: item.name || "",
              languageType: item.languages || "",
              remark: item.remark || "",
              referenceAudio: item.referenceAudio || "",
              referenceText: item.referenceText || "",
              voiceDemo: item.voiceDemo || "",
              sort: Number(item.sort) || 0
            });
          });
        });
        rows.sort((a, b) => a.sort - b.sort);
        this.rows = rows;
      } catch (err) {
        this.rows = [];
      }
      this.loading = false;
    },
    handleSelectionChange(rows) {
      this.selectedRows = rows;
    },
    openAdd() {
      this.dialogTitle = this.$t("ttsModel.add");
      this.form = emptyForm();
      this.generating = false;
      this.form.ttsModelId = this.filterModelId || (this.models[0] ? this.models[0].id : "");
      this.dialogVisible = true;
    },
    openEdit(row) {
      this.dialogTitle = this.$t("ttsModel.edit");
      this.generating = false;
      this.form = {
        id: row.id,
        ttsModelId: row.ttsModelId,
        voiceName: row.voiceName,
        voiceCode: row.voiceCode,
        languageType: row.languageType,
        voiceDemo: row.voiceDemo,
        remark: row.remark,
        referenceAudio: row.referenceAudio,
        referenceText: row.referenceText,
        sort: row.sort
      };
      this.dialogVisible = true;
    },
    save() {
      const form = this.form;
      if (!form.ttsModelId) {
        this.$message.error(this.$t("voiceManagement.providerRequired"));
        return;
      }
      if (!form.voiceName || !form.languageType) {
        this.$message.error(this.$t("ttsModel.voiceCodeNameLanguageRequired"));
        return;
      }
      if (!this.formNeedsReference && !form.voiceCode) {
        this.$message.error(this.$t("ttsModel.voiceCodeNameLanguageRequired"));
        return;
      }
      if (this.formNeedsReference && (!form.referenceAudio || !form.referenceText)) {
        this.$message.error(this.$t("voiceManagement.referenceRequired"));
        return;
      }
      const params = {
        id: form.id,
        ttsModelId: form.ttsModelId,
        voiceCode: form.voiceCode,
        voiceName: form.voiceName,
        languageType: form.languageType,
        remark: form.remark,
        voiceDemo: form.voiceDemo,
        sort: form.sort
      };
      if (this.formNeedsReference) {
        params.referenceAudio = form.referenceAudio;
        params.referenceText = form.referenceText;
      }
      this.saving = true;
      const handler = response => {
        this.saving = false;
        if (response.code === 0) {
          this.$message.success(
            form.id ? this.$t("ttsModel.updateSuccess") : this.$t("ttsModel.saveSuccess")
          );
          this.dialogVisible = false;
          this.loadData();
        } else {
          this.$message.error(response.msg || this.$t("ttsModel.operationFailed"));
        }
      };
      if (form.id) {
        Api.timbre.updateVoice(params, handler);
      } else {
        Api.timbre.saveVoice(params, handler);
      }
    },
    deleteRow(row) {
      const voices = Array.isArray(row) ? row : [row];
      if (voices.length === 0) {
        this.$message.warning(this.$t("ttsModel.selectVoiceToDelete"));
        return;
      }
      this.$confirm(
        this.$t("ttsModel.confirmDeleteVoice", { count: voices.length }),
        this.$t("ttsModel.warning"),
        { type: "warning" }
      )
        .then(() => {
          const ids = voices.map(voice => voice.id);
          if (ids.some(id => !id)) {
            this.$message.error(this.$t("ttsModel.operationFailed"));
            return;
          }
          Api.timbre.deleteVoice(ids, ({ data }) => {
            if (data.code === 0) {
              this.$message.success(
                this.$t("ttsModel.deleteVoiceSuccess", { count: voices.length })
              );
              this.loadData();
            } else {
              this.$message.error(data.msg || this.$t("ttsModel.deleteFailed"));
            }
          });
        })
        .catch(() => {});
    },
    isValidAudioUrl(url) {
      return url && (url.endsWith(".mp3") || url.endsWith(".ogg") || url.endsWith(".wav"));
    },
    generatePreview() {
      if (!this.form.ttsModelId || !this.form.voiceCode) {
        this.$message.warning(this.$t("editVoiceDialog.requiredVoiceCode"));
        return;
      }
      this.generating = true;
      Api.timbre.generateVoiceDemo(
        { ttsModelId: this.form.ttsModelId, voiceCode: this.form.voiceCode, voiceName: this.form.name },
        res => {
          this.generating = false;
          if (res && res.code === 0 && res.data && res.data.url) {
            this.form.voiceDemo = res.data.url;
            this.$message.success(this.$t("ttsModel.generateDemoSuccess"));
          } else {
            this.$message.error((res && res.msg) || this.$t("ttsModel.generateDemoFailed"));
          }
        }
      );
    }
  }
};
</script>

<style scoped>
.welcome {
  height: 100vh;
  display: flex;
  flex-direction: column;
  overflow: hidden;
  background: #f7f7f7;
}
.main-wrapper {
  flex: 1;
  min-height: 0;
  padding: 20px;
}
.content-panel {
  max-width: 1400px;
  margin: 0 auto;
  height: 100%;
}
.voice-card {
  height: 100%;
  display: flex;
  flex-direction: column;
  border-radius: 12px;
}
::v-deep .el-card__body {
  flex: 1;
  min-height: 0;
  display: flex;
  flex-direction: column;
  overflow: hidden;
}
.voice-scroll {
  flex: 1;
  min-height: 0;
  overflow: auto;
}
.toolbar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 16px;
  gap: 12px;
  flex-wrap: wrap;
}
.page-title {
  margin: 0;
  font-size: 20px;
  color: #333;
}
.toolbar-ops {
  display: flex;
  align-items: center;
  gap: 10px;
  flex-wrap: wrap;
}
.voice-help {
  margin-bottom: 16px;
  padding: 12px 16px;
  border-left: 3px solid #5778ff;
  background: #f4f7ff;
  border-radius: 6px;
  color: #4a5568;
  line-height: 1.7;
}
.voice-help-title {
  font-weight: 600;
  color: #2f3a56;
  margin-bottom: 2px;
}
.voice-help-body {
  font-size: 13px;
}
.form-hint {
  margin-top: 6px;
  font-size: 12px;
  color: #909399;
  line-height: 1.6;
}
.action-buttons {
  flex-shrink: 0;
  z-index: 5;
  margin: 16px -20px -20px;
  padding: 12px 20px;
  background: #fff;
  border-top: 1px solid #ebeef5;
  box-shadow: 0 -4px 8px rgba(0, 0, 0, 0.06);
  display: flex;
  gap: 12px;
}
.generate-preview-row {
  margin-top: 8px;
  display: flex;
  align-items: center;
  gap: 10px;
}
.generate-preview-tip {
  font-size: 12px;
  color: #909399;
}
</style>

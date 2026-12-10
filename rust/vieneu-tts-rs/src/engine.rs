use ndarray::{Array1, Array2, Array3, Array4, ArrayView1, Axis};
use ort::ep::{DirectML, CUDA};
use ort::session::builder::GraphOptimizationLevel;
use ort::session::Session;
use ort::value::Tensor;
use rand::thread_rng;
use std::io::Cursor;
use std::path::PathBuf;
use std::sync::{Mutex, OnceLock};
use std::time::Instant;
#[cfg(windows)]
use std::os::windows::ffi::OsStrExt;
use tokenizers::Tokenizer;

static SHARED_ORT_ENV: OnceLock<ort::environment::Environment> = OnceLock::new();

/// Returns the single shared ONNX Runtime environment for the entire process,
/// allowing both VieNeu-TTS and OCR engines to share CUDA/DirectML execution providers.
pub fn shared_ort_env() -> Result<ort::environment::Environment, VieneuError> {
    if let Some(env) = SHARED_ORT_ENV.get() {
        return Ok(env.clone());
    }
    let env = ort::init().with_name("livesub-gpu").build()?;
    let _ = SHARED_ORT_ENV.set(env.clone());
    Ok(SHARED_ORT_ENV.get().cloned().unwrap_or(env))
}

use crate::error::VieneuError;
use crate::heads::VieneuHeads;
use crate::phonemizer::VieneuPhonemizer;
use crate::sampling::{sample, RepetitionHistory, DEFAULT_REP_WINDOW};
use crate::voices::VoiceRegistry;

pub const SAMPLE_RATE: u32 = 48_000;
pub const AUDIO_PAD: i64 = 1024;
pub const TPS: i64 = 3;
pub const TPE: i64 = 4;
pub const SGS: i64 = 5;
pub const EOS_SPEECH: i64 = 6;
pub const REF_SLOT: i64 = 7;
pub const DEFAULT_STYLE_ID: i64 = 16;
pub const NUM_LAYERS: usize = 12;

#[cfg(test)]
fn predicts_speech_end(logits: &[f32]) -> bool {
    let mut best_index = 0usize;
    let mut best_value = f32::NEG_INFINITY;
    for (index, &value) in logits.iter().enumerate() {
        if value > best_value {
            best_value = value;
            best_index = index;
        }
    }
    best_index as i64 == EOS_SPEECH
}

const PAST_K_NAMES: [&str; 12] = [
    "past_k_0",
    "past_k_1",
    "past_k_2",
    "past_k_3",
    "past_k_4",
    "past_k_5",
    "past_k_6",
    "past_k_7",
    "past_k_8",
    "past_k_9",
    "past_k_10",
    "past_k_11",
];
const PAST_V_NAMES: [&str; 12] = [
    "past_v_0",
    "past_v_1",
    "past_v_2",
    "past_v_3",
    "past_v_4",
    "past_v_5",
    "past_v_6",
    "past_v_7",
    "past_v_8",
    "past_v_9",
    "past_v_10",
    "past_v_11",
];

const CODEC_TRANSFORMER_INPUTS: [&str; 4] = [
    "transformer_offset_0",
    "transformer_offset_1",
    "transformer_offset_2",
    "transformer_offset_3",
];
const CODEC_ATTN_CONTEXTS: [usize; 12] = [
    500, 500, 500, 500, 800, 800, 1200, 1200, 1600, 1600, 1600, 1600,
];
const STREAM_LEAD_IN_FRAMES: usize = 6;
const STREAM_MAX_CHUNK_FRAMES: usize = 25;
#[cfg(test)]
const STREAM_REGULAR_CHUNK_FRAMES: usize = 8;

struct CodecAttentionState {
    offset: Array1<i32>,
    keys: Array4<f32>,
    values: Array4<f32>,
    positions: Array2<i32>,
}

struct CodecStreamState {
    transformer_offsets: Vec<Array1<i32>>,
    attention: Vec<CodecAttentionState>,
}

impl CodecStreamState {
    fn new() -> Self {
        Self {
            transformer_offsets: (0..4).map(|_| Array1::zeros(1)).collect(),
            attention: CODEC_ATTN_CONTEXTS
                .iter()
                .map(|&context| CodecAttentionState {
                    offset: Array1::zeros(1),
                    keys: Array4::zeros((1, 4, context, 64)),
                    values: Array4::zeros((1, 4, context, 64)),
                    positions: Array2::from_elem((1, context), -1),
                })
                .collect(),
        }
    }
}

pub struct VieneuEngineConfig {
    pub onnx_dir: PathBuf,
    pub codec_onnx_path: PathBuf,
    pub tokenizer_path: PathBuf,
    pub heads_dir: PathBuf,
    pub dict_path: PathBuf,
}

fn resolve_vieneu_path(candidates: &[&str]) -> PathBuf {
    let mut roots: Vec<PathBuf> = Vec::new();
    if let Ok(exe) = std::env::current_exe() {
        if let Some(dir) = exe.parent() {
            roots.push(dir.to_path_buf());
            if let Some(p1) = dir.parent() {
                roots.push(p1.to_path_buf());
                if let Some(p2) = p1.parent() {
                    roots.push(p2.to_path_buf());
                }
            }
        }
    }
    if let Ok(cwd) = std::env::current_dir() {
        roots.push(cwd.clone());
        if let Some(parent) = cwd.parent() {
            roots.push(parent.to_path_buf());
        }
    }
    if let Some(local_app_data) = std::env::var_os("LOCALAPPDATA") {
        roots.push(PathBuf::from(local_app_data).join("LiveSub Studio"));
    }
    roots.push(PathBuf::from(r"C:\dich"));

    for rel in candidates {
        for root in &roots {
            let p = root.join(rel);
            if p.exists() {
                return p;
            }
        }
    }
    PathBuf::from(candidates[0])
}

impl Default for VieneuEngineConfig {
    fn default() -> Self {
        let onnx_dir = resolve_vieneu_path(&["models/vieneu"]);
        let codec_path =
            resolve_vieneu_path(&["models/moss_codec/moss_audio_tokenizer_decode_full.onnx"]);
        let heads_dir = resolve_vieneu_path(&["models/vieneu_heads"]);
        let dict_path = resolve_vieneu_path(&[
            "models/vieneu/sea_g2p.bin",
            "tools/sea-g2p/python/sea_g2p/sea_g2p.bin",
        ]);

        Self {
            tokenizer_path: onnx_dir.join("tokenizer.json"),
            onnx_dir,
            codec_onnx_path: codec_path,
            heads_dir,
            dict_path,
        }
    }
}

pub struct VieneuEngine {
    _env: ort::environment::Environment,
    sess_pre: Mutex<Session>,
    sess_dec: Mutex<Session>,
    sess_ac: Mutex<Session>,
    sess_codec: Mutex<Session>,
    sess_codec_step: Option<Mutex<Session>>,
    tokenizer: Tokenizer,
    heads: VieneuHeads,
    voices: VoiceRegistry,
    phonemizer: VieneuPhonemizer,
    execution_provider: &'static str,
}

impl VieneuEngine {
    pub fn new(config: VieneuEngineConfig) -> Result<Self, VieneuError> {
        prepare_cuda_runtime_path();
        let env = shared_ort_env()?;
        let cpu_threads = (std::thread::available_parallelism()
            .map(|n| n.get())
            .unwrap_or(4)
            / 2)
        .max(2)
        .min(4);

        #[derive(Clone, Copy)]
        enum EpMode {
            Cuda,
            DirectMl,
            Cpu,
        }

        let create_session = |path: &PathBuf, mode: EpMode| -> Result<Session, VieneuError> {
            let b = Session::builder(&env)?
                .with_optimization_level(GraphOptimizationLevel::Level3)
                .unwrap_or_else(|e| e.recover())
                .with_intra_threads(match mode {
                    EpMode::Cpu => cpu_threads,
                    EpMode::Cuda | EpMode::DirectMl => 1,
                })
                .unwrap_or_else(|e| e.recover());

            let mut b = match mode {
                EpMode::Cuda => b
                    .with_execution_providers([CUDA::default().build().error_on_failure()])
                    .map_err(|e| VieneuError::Ort(e.to_string()))?,
                EpMode::DirectMl => b
                    .with_execution_providers([DirectML::default().build().error_on_failure()])
                    .map_err(|e| VieneuError::Ort(e.to_string()))?,
                EpMode::Cpu => b,
            };
            Ok(b.commit_from_file(path)?)
        };

        let prefill_path = config.onnx_dir.join("vieneu_prefill.onnx");
        let decode_path = config.onnx_dir.join("vieneu_decode_step.onnx");
        let acoustic_path = config.onnx_dir.join("vieneu_acoustic_cached.onnx");

        let (ep_mode, ep_name, sess_pre) = match create_session(&prefill_path, EpMode::Cuda) {
            Ok(s) => (EpMode::Cuda, "NVIDIA CUDA Hardware GPU", s),
            Err(cuda_err) => {
                eprintln!("VieNeu CUDA EP unavailable: {cuda_err}");
                match create_session(&prefill_path, EpMode::DirectMl) {
                    Ok(s) => (EpMode::DirectMl, "DirectML GPU (RTX 3050 DirectX 12)", s),
                    Err(dml_err) => {
                        tracing::warn!(
                            "VieNeu GPU unavailable (CUDA: {}; DirectML: {}), using CPU",
                            cuda_err, dml_err
                        );
                        let s = create_session(&prefill_path, EpMode::Cpu)?;
                        (EpMode::Cpu, "CPU fallback (GPU unavailable)", s)
                    }
                }
            }
        };

        println!(
            "🚀 VieNeu-TTS: Đang kích hoạt tăng tốc phần cứng -> {}",
            ep_name
        );
        tracing::info!(
            "Loading VieNeu-TTS models from {:?} ({})",
            config.onnx_dir,
            ep_name
        );

        let sess_dec = create_session(&decode_path, ep_mode)?;
        let sess_ac = create_session(&acoustic_path, ep_mode)?;
        let sess_codec = create_session(&config.codec_onnx_path, ep_mode)?;
        let codec_step_path = config
            .codec_onnx_path
            .parent()
            .map(|dir| dir.join("moss_audio_tokenizer_decode_step.onnx"));
        let sess_codec_step = codec_step_path
            .filter(|path| path.exists())
            .map(|path| create_session(&path, ep_mode).map(Mutex::new))
            .transpose()?;

        let tokenizer = Tokenizer::from_file(&config.tokenizer_path)
            .map_err(|e| VieneuError::Tokenizer(e.to_string()))?;

        let heads = VieneuHeads::load_from_dir(&config.heads_dir)?;
        let voices = VoiceRegistry::from_embedded()?;
        let phonemizer = VieneuPhonemizer::new(&config.dict_path)?;

        Ok(Self {
            _env: env,
            sess_pre: Mutex::new(sess_pre),
            sess_dec: Mutex::new(sess_dec),
            sess_ac: Mutex::new(sess_ac),
            sess_codec: Mutex::new(sess_codec),
            sess_codec_step,
            tokenizer,
            heads,
            voices,
            phonemizer,
            execution_provider: ep_name,
        })
    }

    /// Execution provider actually selected by ONNX Runtime at startup.
    pub fn execution_provider(&self) -> &'static str {
        self.execution_provider
    }

    /// Initializes CUDA kernels and codec state before the first real cue.
    pub fn warm_up(&self) -> Result<(), VieneuError> {
        self.infer_stream("Xin chao", &self.voices.default_voice, |_chunk| Ok(()))
    }

    pub fn list_voices(&self) -> Vec<String> {
        self.voices.list_voices()
    }

    pub fn default_voice(&self) -> &str {
        &self.voices.default_voice
    }

    pub fn infer(&self, text: &str, voice_query: &str) -> Result<Vec<u8>, VieneuError> {
        let mut frames = Vec::new();
        self.generate_frames(text, voice_query, |frame, _eos| {
            frames.push(frame);
            Ok(())
        })?;
        self.decode_full_wav(&frames)
    }

    /// Streams one uninterrupted VieNeu utterance as 48 kHz mono PCM.
    ///
    /// Text is prefetched exactly once and every batch continues the same
    /// autoregressive/KV-cache and codec state. Chunk boundaries are transport
    /// boundaries only: they never reset speaker tone, rhythm, or prosody.
    pub fn infer_stream<F>(
        &self,
        text: &str,
        voice_query: &str,
        mut emit: F,
    ) -> Result<(), VieneuError>
    where
        F: FnMut(&[i16]) -> Result<(), VieneuError>,
    {
        if self.sess_codec_step.is_none() {
            let wav = self.infer(text, voice_query)?;
            let pcm = wav_pcm_s16le(&wav).ok_or_else(|| {
                VieneuError::InvalidTensor("VieNeu fallback did not return PCM WAV".to_string())
            })?;
            return emit(&pcm);
        }

        let mut codec_state = CodecStreamState::new();
        let mut pending = Vec::<[i32; 16]>::with_capacity(STREAM_MAX_CHUNK_FRAMES);
        let mut emitted_samples = 0usize;
        let mut first_emit_at: Option<Instant> = None;

        self.generate_frames(text, voice_query, |frame, eos| {
            pending.push(frame);
            let target = match first_emit_at {
                None => STREAM_LEAD_IN_FRAMES,
                Some(started) => {
                    let lead = emitted_samples as f64 / SAMPLE_RATE as f64
                        - started.elapsed().as_secs_f64();
                    if lead < 0.20 {
                        STREAM_LEAD_IN_FRAMES
                    } else if lead < 0.55 {
                        6
                    } else if lead < 1.10 {
                        8
                    } else {
                        STREAM_MAX_CHUNK_FRAMES
                    }
                }
            };

            if pending.len() >= target || eos {
                let pcm = self.decode_stream_chunk(&pending, &mut codec_state)?;
                pending.clear();
                if !pcm.is_empty() {
                    if first_emit_at.is_none() {
                        first_emit_at = Some(Instant::now());
                    }
                    emitted_samples += pcm.len();
                    emit(&pcm)?;
                }
            }
            Ok(())
        })?;

        if !pending.is_empty() {
            let pcm = self.decode_stream_chunk(&pending, &mut codec_state)?;
            if !pcm.is_empty() {
                emit(&pcm)?;
            }
        }
        Ok(())
    }

    #[cfg(test)]
    fn stream_chunk_target(has_emitted: bool) -> usize {
        if has_emitted {
            STREAM_REGULAR_CHUNK_FRAMES
        } else {
            STREAM_LEAD_IN_FRAMES
        }
    }

    fn generate_frames<F>(
        &self,
        text: &str,
        voice_query: &str,
        mut on_frame: F,
    ) -> Result<(), VieneuError>
    where
        F: FnMut([i32; 16], bool) -> Result<(), VieneuError>,
    {
        let text = text.trim();
        if text.is_empty() {
            return Ok(());
        }

        let (voice_name, preset) = self
            .voices
            .get_voice(voice_query)
            .ok_or_else(|| VieneuError::VoiceNotFound(voice_query.to_string()))?;

        tracing::info!(
            "Synthesizing with VieNeu-TTS voice '{}' for: {}",
            voice_name,
            text
        );

        let phonemes = self.phonemizer.phonemize(text);
        if phonemes.trim().is_empty() {
            return Ok(());
        }

        let encoding = self
            .tokenizer
            .encode(phonemes.as_str(), false)
            .map_err(|e| VieneuError::Tokenizer(e.to_string()))?;
        let phone_ids = encoding.get_ids();

        let style_id = match preset.style.as_deref() {
            Some("tin_tuc") => 17,
            Some("doc_truyen") => 18,
            _ => DEFAULT_STYLE_ID,
        };

        let mut text_ids = Vec::with_capacity(phone_ids.len() + 3);
        text_ids.push(style_id);
        text_ids.push(TPS);
        for &pid in phone_ids {
            text_ids.push(pid as i64);
        }
        text_ids.push(TPE);

        let ref_codes = &preset.codes;
        let t_text = text_ids.len();
        let t_ref = ref_codes.len();
        let t_prompt = t_text + t_ref;

        let mut rows = Array2::<i64>::from_elem((t_prompt, 17), AUDIO_PAD);
        for t in 0..t_text {
            rows[[t, 0]] = text_ids[t];
        }
        for r in 0..t_ref {
            let row_idx = t_text + r;
            rows[[row_idx, 0]] = REF_SLOT;
            for ch in 0..16 {
                rows[[row_idx, ch + 1]] = ref_codes[r][ch];
            }
        }

        let anchor = self.heads.speaker_anchor(&preset.speaker_emb)?;
        let prompt_embeds = self.heads.embed_rows(&rows, Some(&anchor));

        // Run prefill session
        let (mut h, mut past_k, mut past_v) = {
            let mut pre_sess = self.sess_pre.lock().unwrap();
            let prompt_inputs = ort::inputs![
                "inputs_embeds" => Tensor::from_array(prompt_embeds)?,
            ];
            let outputs = pre_sess.run(prompt_inputs)?;

            let (_, hidden_slice) = outputs[0].try_extract_tensor::<f32>()?;
            let offset = (t_prompt - 1) * 768;
            let last_h = hidden_slice[offset..offset + 768].to_vec();

            let mut pk = Vec::with_capacity(NUM_LAYERS);
            let mut pv = Vec::with_capacity(NUM_LAYERS);
            for i in 0..NUM_LAYERS {
                let (shape, data) = outputs[1 + i].try_extract_tensor::<f32>()?;
                let dims = shape.as_ref();
                let arr = Array4::from_shape_vec(
                    (
                        dims[0] as usize,
                        dims[1] as usize,
                        dims[2] as usize,
                        dims[3] as usize,
                    ),
                    data.to_vec(),
                )
                .map_err(|e| VieneuError::InvalidTensor(format!("past_k_{}: {}", i, e)))?;
                pk.push(arr);
            }
            for i in 0..NUM_LAYERS {
                let (shape, data) = outputs[1 + NUM_LAYERS + i].try_extract_tensor::<f32>()?;
                let dims = shape.as_ref();
                let arr = Array4::from_shape_vec(
                    (
                        dims[0] as usize,
                        dims[1] as usize,
                        dims[2] as usize,
                        dims[3] as usize,
                    ),
                    data.to_vec(),
                )
                .map_err(|e| VieneuError::InvalidTensor(format!("past_v_{}: {}", i, e)))?;
                pv.push(arr);
            }
            (last_h, pk, pv)
        };

        let max_expected = (3.0 + (1.15 * phone_ids.len() as f32).ceil())
            .max(6.0)
            .min(180.0) as usize;
        let max_frames = max_expected;

        let temperature = 0.8f32;
        let top_k = 25usize;
        let top_p = 0.95f32;
        let rep_pen = 1.2f32;

        let mut rng = thread_rng();
        let mut history = RepetitionHistory::new(16, DEFAULT_REP_WINDOW);
        let mut generated_frames = 0usize;

        let mut ac_sess = self.sess_ac.lock().unwrap();
        let mut dec_sess = self.sess_dec.lock().unwrap();

        let empty_past_k = Array4::<f32>::zeros((1, 8, 0, 96));
        let empty_past_v = Array4::<f32>::zeros((1, 8, 0, 96));

        // Precompute channel position IDs and allocate channel embedding buffer once
        let pos_ch_list: Vec<Array2<i64>> = (1..16)
            .map(|ch| Array2::from_shape_vec((1, 1), vec![ch as i64 + 1]).unwrap())
            .collect();
        let mut emb_ch = Array3::<f32>::zeros((1, 1, 768));

        let min_speech_frames = ((phone_ids.len() as f32) * 0.70).floor().max(3.0) as usize;

        for t in 0..max_frames {
            // Acoustic frame generation
            let mut tok = Array3::<f32>::zeros((1, 2, 768));
            for j in 0..768 {
                tok[[0, 0, j]] = h[j];
                tok[[0, 1, j]] = self.heads.text_emb[[SGS as usize, j]];
            }

            let pos_ids = Array2::<i64>::from_shape_vec((1, 2), vec![0, 1])
                .map_err(|e| VieneuError::InvalidTensor(e.to_string()))?;

            let ac_inputs = ort::inputs![
                "token_emb" => Tensor::from_array(tok)?,
                "position_ids" => Tensor::from_array(pos_ids)?,
                "past_k_0" => Tensor::from_array(empty_past_k.clone())?,
                "past_v_0" => Tensor::from_array(empty_past_v.clone())?,
            ];

            let (slot0, slot1, mut pk_ac, mut pv_ac) = {
                let ac_out = ac_sess.run(ac_inputs)?;
                let (_, hidden_data) = ac_out[0].try_extract_tensor::<f32>()?;
                let slot0 = hidden_data[0..768].to_vec();
                let slot1 = hidden_data[768..1536].to_vec();

                let (s1, d1) = ac_out[1].try_extract_tensor::<f32>()?;
                let dims1 = s1.as_ref();
                let pk = Array4::from_shape_vec(
                    (
                        dims1[0] as usize,
                        dims1[1] as usize,
                        dims1[2] as usize,
                        dims1[3] as usize,
                    ),
                    d1.to_vec(),
                )
                .map_err(|e| VieneuError::InvalidTensor(e.to_string()))?;

                let (s2, d2) = ac_out[2].try_extract_tensor::<f32>()?;
                let dims2 = s2.as_ref();
                let pv = Array4::from_shape_vec(
                    (
                        dims2[0] as usize,
                        dims2[1] as usize,
                        dims2[2] as usize,
                        dims2[3] as usize,
                    ),
                    d2.to_vec(),
                )
                .map_err(|e| VieneuError::InvalidTensor(e.to_string()))?;

                (slot0, slot1, pk, pv)
            };

            // Sample code 0 from slot1 (vectorized dot product)
            let slot1_arr = ArrayView1::from(&slot1);
            let emb0 = self.heads.audio_emb.index_axis(Axis(0), 0);
            let logits0_arr = emb0.dot(&slot1_arr);
            let logits0 = logits0_arr.as_slice().unwrap();

            let code0 = sample(
                logits0,
                temperature,
                top_k,
                top_p,
                rep_pen,
                history.get_channel(0),
                &mut rng,
            );
            history.add(0, code0);

            let mut current_codes = [0i64; 16];
            current_codes[0] = code0;

            // Generate channels 1..15
            for ch in 1..16 {
                let prev_code = current_codes[ch - 1] as usize;
                for h_idx in 0..768 {
                    emb_ch[[0, 0, h_idx]] = self.heads.audio_emb[[ch - 1, prev_code, h_idx]];
                }

                let pos_ch = &pos_ch_list[ch - 1];

                let ch_inputs = ort::inputs![
                    "token_emb" => Tensor::from_array(emb_ch.clone())?,
                    "position_ids" => Tensor::from_array(pos_ch.clone())?,
                    "past_k_0" => Tensor::from_array(pk_ac)?,
                    "past_v_0" => Tensor::from_array(pv_ac)?,
                ];

                let (vec_ch, next_pk, next_pv) = {
                    let out_ch = ac_sess.run(ch_inputs)?;
                    let (_, h_ch_data) = out_ch[0].try_extract_tensor::<f32>()?;
                    let vec_ch = h_ch_data[0..768].to_vec();

                    let (s1, d1) = out_ch[1].try_extract_tensor::<f32>()?;
                    let dims1 = s1.as_ref();
                    let pk = Array4::from_shape_vec(
                        (
                            dims1[0] as usize,
                            dims1[1] as usize,
                            dims1[2] as usize,
                            dims1[3] as usize,
                        ),
                        d1.to_vec(),
                    )
                    .map_err(|e| VieneuError::InvalidTensor(e.to_string()))?;

                    let (s2, d2) = out_ch[2].try_extract_tensor::<f32>()?;
                    let dims2 = s2.as_ref();
                    let pv = Array4::from_shape_vec(
                        (
                            dims2[0] as usize,
                            dims2[1] as usize,
                            dims2[2] as usize,
                            dims2[3] as usize,
                        ),
                        d2.to_vec(),
                    )
                    .map_err(|e| VieneuError::InvalidTensor(e.to_string()))?;

                    (vec_ch, pk, pv)
                };

                pk_ac = next_pk;
                pv_ac = next_pv;

                // Vectorized channel projection
                let vec_ch_arr = ArrayView1::from(&vec_ch);
                let emb_ch_view = self.heads.audio_emb.index_axis(Axis(0), ch);
                let logits_ch_arr = emb_ch_view.dot(&vec_ch_arr);
                let logits_ch = logits_ch_arr.as_slice().unwrap();

                let code_ch = sample(
                    logits_ch,
                    temperature,
                    top_k,
                    top_p,
                    rep_pen,
                    history.get_channel(ch),
                    &mut rng,
                );
                history.add(ch, code_ch);
                current_codes[ch] = code_ch;
            }

            // Check EOS from slot0 (vectorized dot product)
            let slot0_arr = ArrayView1::from(&slot0);
            let text_logits_arr = self.heads.text_emb.dot(&slot0_arr);
            let text_logits = text_logits_arr.as_slice().unwrap();

            let mut best_text_val = f32::NEG_INFINITY;
            let mut best_text_idx = 0;
            for (idx, &value) in text_logits.iter().enumerate() {
                if value > best_text_val {
                    best_text_val = value;
                    best_text_idx = idx;
                }
            }
            let eos = best_text_idx as i64 == EOS_SPEECH
                || (t >= min_speech_frames
                    && text_logits[EOS_SPEECH as usize] >= best_text_val - 1.35);

            let mut frame_i32 = [0i32; 16];
            for k in 0..16 {
                frame_i32[k] = current_codes[k] as i32;
            }
            generated_frames += 1;
            on_frame(frame_i32, eos)?;

            if eos {
                break;
            }

            // Next step in decode backbone
            let mut slot_rows = Array2::<i64>::from_elem((1, 17), AUDIO_PAD);
            slot_rows[[0, 0]] = SGS;
            for k in 0..16 {
                slot_rows[[0, k + 1]] = current_codes[k];
            }
            let se = self.heads.embed_rows(&slot_rows, Some(&anchor));

            let pos_dec = Array2::<i64>::from_shape_vec((1, 1), vec![(t_prompt + t) as i64])
                .map_err(|e| VieneuError::InvalidTensor(e.to_string()))?;

            let mut dec_inputs = ort::inputs![
                "inputs_embeds" => Tensor::from_array(se)?,
                "position_ids" => Tensor::from_array(pos_dec)?,
            ];
            for i in 0..NUM_LAYERS {
                dec_inputs.push((
                    PAST_K_NAMES[i].into(),
                    Tensor::from_array(past_k[i].clone())?.into(),
                ));
                dec_inputs.push((
                    PAST_V_NAMES[i].into(),
                    Tensor::from_array(past_v[i].clone())?.into(),
                ));
            }

            let dec_out = dec_sess.run(dec_inputs)?;
            let (_, h_dec_data) = dec_out[0].try_extract_tensor::<f32>()?;
            h = h_dec_data[0..768].to_vec();

            for i in 0..NUM_LAYERS {
                let (s, d) = dec_out[1 + i].try_extract_tensor::<f32>()?;
                let dims = s.as_ref();
                past_k[i] = Array4::from_shape_vec(
                    (
                        dims[0] as usize,
                        dims[1] as usize,
                        dims[2] as usize,
                        dims[3] as usize,
                    ),
                    d.to_vec(),
                )
                .map_err(|e| VieneuError::InvalidTensor(e.to_string()))?;
            }
            for i in 0..NUM_LAYERS {
                let (s, d) = dec_out[1 + NUM_LAYERS + i].try_extract_tensor::<f32>()?;
                let dims = s.as_ref();
                past_v[i] = Array4::from_shape_vec(
                    (
                        dims[0] as usize,
                        dims[1] as usize,
                        dims[2] as usize,
                        dims[3] as usize,
                    ),
                    d.to_vec(),
                )
                .map_err(|e| VieneuError::InvalidTensor(e.to_string()))?;
            }
        }

        if generated_frames == 0 {
            return Err(VieneuError::EmptyAudio);
        }

        drop(ac_sess);
        drop(dec_sess);

        Ok(())
    }

    fn decode_full_wav(&self, frames: &[[i32; 16]]) -> Result<Vec<u8>, VieneuError> {
        if frames.is_empty() {
            return Err(VieneuError::EmptyAudio);
        }

        // MOSS Codec Decode
        let n_frames = frames.len();
        let mut codes_arr = Array3::<i32>::zeros((1, n_frames, 16));
        for (i, frame) in frames.iter().enumerate() {
            for ch in 0..16 {
                codes_arr[[0, i, ch]] = frame[ch];
            }
        }
        let lengths = Array1::<i32>::from_shape_vec(1, vec![n_frames as i32])
            .map_err(|e| VieneuError::InvalidTensor(e.to_string()))?;

        let mut mono_waveform = {
            let mut codec = self.sess_codec.lock().unwrap();
            let codec_inputs = ort::inputs![
                "audio_codes" => Tensor::from_array(codes_arr)?,
                "audio_code_lengths" => Tensor::from_array(lengths)?,
            ];
            let out = codec.run(codec_inputs)?;
            let (shape, wav_data) = out[0].try_extract_tensor::<f32>()?;
            let dims = shape.as_ref();
            let n_samples = dims[2] as usize;
            let mut mono = Vec::with_capacity(n_samples);
            let ch0 = &wav_data[0..n_samples];
            let ch1 = &wav_data[n_samples..2 * n_samples];
            for s in 0..n_samples {
                mono.push((ch0[s] + ch1[s]) * 0.5);
            }
            mono
        };

        // Smooth cosine micro-fade at boundaries (fade-in ~10ms, fade-out ~15ms)
        // to completely eliminate neural codec DC offset discontinuities / click-pop artifacts.
        if mono_waveform.len() > 64 {
            let fade_in_samples = (SAMPLE_RATE as usize * 10 / 1000).min(mono_waveform.len() / 4);
            for i in 0..fade_in_samples {
                let factor =
                    0.5 * (1.0 - (std::f32::consts::PI * i as f32 / fade_in_samples as f32).cos());
                mono_waveform[i] *= factor;
            }
            let fade_out_samples = (SAMPLE_RATE as usize * 15 / 1000).min(mono_waveform.len() / 4);
            let len = mono_waveform.len();
            for i in 0..fade_out_samples {
                let factor =
                    0.5 * (1.0 - (std::f32::consts::PI * i as f32 / fade_out_samples as f32).cos());
                mono_waveform[len - 1 - i] *= factor;
            }
        }

        let mut cursor = Cursor::new(Vec::new());
        let spec = hound::WavSpec {
            channels: 1,
            sample_rate: SAMPLE_RATE,
            bits_per_sample: 16,
            sample_format: hound::SampleFormat::Int,
        };
        let mut writer = hound::WavWriter::new(&mut cursor, spec)?;
        for &s in &mono_waveform {
            let clamped = (s.max(-1.0).min(1.0) * 32767.0) as i16;
            writer.write_sample(clamped)?;
        }
        writer.finalize()?;

        Ok(cursor.into_inner())
    }

    fn decode_stream_chunk(
        &self,
        frames: &[[i32; 16]],
        state: &mut CodecStreamState,
    ) -> Result<Vec<i16>, VieneuError> {
        if frames.is_empty() {
            return Ok(Vec::new());
        }
        let Some(codec_mutex) = &self.sess_codec_step else {
            return Err(VieneuError::InvalidTensor(
                "MOSS streaming codec session is unavailable".to_string(),
            ));
        };

        let mut codes = Array3::<i32>::zeros((1, frames.len(), 16));
        for (frame_idx, frame) in frames.iter().enumerate() {
            for channel in 0..16 {
                codes[[0, frame_idx, channel]] = frame[channel];
            }
        }
        let lengths = Array1::from_vec(vec![frames.len() as i32]);
        let mut inputs = ort::inputs![
            "audio_codes" => Tensor::from_array(codes)?,
            "audio_code_lengths" => Tensor::from_array(lengths)?,
        ];
        for (index, name) in CODEC_TRANSFORMER_INPUTS.iter().enumerate() {
            inputs.push((
                (*name).into(),
                Tensor::from_array(state.transformer_offsets[index].clone())?.into(),
            ));
        }
        for (index, cache) in state.attention.iter().enumerate() {
            inputs.push((
                format!("attn_offset_{index}").into(),
                Tensor::from_array(cache.offset.clone())?.into(),
            ));
            inputs.push((
                format!("attn_cached_keys_{index}").into(),
                Tensor::from_array(cache.keys.clone())?.into(),
            ));
            inputs.push((
                format!("attn_cached_values_{index}").into(),
                Tensor::from_array(cache.values.clone())?.into(),
            ));
            inputs.push((
                format!("attn_cached_positions_{index}").into(),
                Tensor::from_array(cache.positions.clone())?.into(),
            ));
        }

        let mut codec = codec_mutex
            .lock()
            .map_err(|_| VieneuError::Ort("streaming codec mutex poisoned".to_string()))?;
        let outputs = codec.run(inputs)?;

        let (audio_shape, audio) = outputs[0].try_extract_tensor::<f32>()?;
        let (_, audio_lengths) = outputs[1].try_extract_tensor::<i32>()?;
        let dims = audio_shape.as_ref();
        if dims.len() != 3 || dims[1] < 1 || audio_lengths.is_empty() {
            return Err(VieneuError::InvalidTensor(format!(
                "unexpected streaming codec audio shape: {dims:?}"
            )));
        }
        let available = dims[2] as usize;
        let sample_count = (audio_lengths[0].max(0) as usize).min(available);
        let channel_count = dims[1] as usize;
        let mut pcm = Vec::with_capacity(sample_count);
        for sample in 0..sample_count {
            let mut mixed = 0.0f32;
            for channel in 0..channel_count {
                mixed += audio[channel * available + sample];
            }
            mixed /= channel_count as f32;
            pcm.push((mixed.clamp(-1.0, 1.0) * 32767.0) as i16);
        }

        let mut output_index = 2usize;
        for transformer in &mut state.transformer_offsets {
            let (_, data) = outputs[output_index].try_extract_tensor::<i32>()?;
            *transformer = Array1::from_vec(data.to_vec());
            output_index += 1;
        }
        for cache in &mut state.attention {
            let (_, offset) = outputs[output_index].try_extract_tensor::<i32>()?;
            cache.offset = Array1::from_vec(offset.to_vec());
            output_index += 1;

            let (shape, data) = outputs[output_index].try_extract_tensor::<f32>()?;
            let dims = shape.as_ref();
            cache.keys = Array4::from_shape_vec(
                (
                    dims[0] as usize,
                    dims[1] as usize,
                    dims[2] as usize,
                    dims[3] as usize,
                ),
                data.to_vec(),
            )
            .map_err(|e| VieneuError::InvalidTensor(e.to_string()))?;
            output_index += 1;

            let (shape, data) = outputs[output_index].try_extract_tensor::<f32>()?;
            let dims = shape.as_ref();
            cache.values = Array4::from_shape_vec(
                (
                    dims[0] as usize,
                    dims[1] as usize,
                    dims[2] as usize,
                    dims[3] as usize,
                ),
                data.to_vec(),
            )
            .map_err(|e| VieneuError::InvalidTensor(e.to_string()))?;
            output_index += 1;

            let (shape, data) = outputs[output_index].try_extract_tensor::<i32>()?;
            let dims = shape.as_ref();
            cache.positions =
                Array2::from_shape_vec((dims[0] as usize, dims[1] as usize), data.to_vec())
                    .map_err(|e| VieneuError::InvalidTensor(e.to_string()))?;
            output_index += 1;
        }

        Ok(pcm)
    }
}

fn prepare_cuda_runtime_path() {
    #[cfg(windows)]
    {
        let mut candidates = Vec::new();
        if let Ok(cwd) = std::env::current_dir() {
            let mut base = Some(cwd.as_path());
            for _ in 0..5 {
                if let Some(path) = base {
                    candidates.push(path.join("models/whisper/cuda/Release"));
                    base = path.parent();
                }
            }
        }
        if let Ok(exe) = std::env::current_exe() {
            if let Some(root) = exe.parent() {
                let mut base = Some(root);
                for _ in 0..8 {
                    if let Some(path) = base {
                        candidates.push(path.join("models/whisper/cuda/Release"));
                        base = path.parent();
                    }
                }
            }
        }
        let mut path = std::env::split_paths(&std::env::var_os("PATH").unwrap_or_default())
            .collect::<Vec<_>>();
        for candidate in candidates {
            if candidate.is_dir() && !path.iter().any(|entry| entry == &candidate) {
                path.insert(0, candidate);
            }
        }
        if let Ok(joined) = std::env::join_paths(path) {
            std::env::set_var("PATH", joined);
        }
        if let Some(cuda_dir) = std::env::split_paths(&std::env::var_os("PATH").unwrap_or_default())
            .find(|entry| entry.join("cublasLt64_13.dll").is_file())
        {
            eprintln!("VieNeu CUDA runtime directory: {}", cuda_dir.display());
            let wide: Vec<u16> = cuda_dir
                .as_os_str()
                .encode_wide()
                .chain(std::iter::once(0))
                .collect();
            // SAFETY: `wide` is NUL-terminated and remains alive for the call.
            unsafe {
                SetDllDirectoryW(wide.as_ptr());
            }
            for dll in [
                "cudart64_13.dll",
                "cublas64_13.dll",
                "cublasLt64_13.dll",
                "cudnn64_9.dll",
                "cudnn_ops64_9.dll",
                "cudnn_cnn64_9.dll",
                "cudnn_adv64_9.dll",
            ] {
                let full = cuda_dir.join(dll);
                if !full.is_file() {
                    continue;
                }
                let dll_wide: Vec<u16> = full
                    .as_os_str()
                    .encode_wide()
                    .chain(std::iter::once(0))
                    .collect();
                // SAFETY: `dll_wide` is NUL-terminated and the loaded modules remain valid for the process.
                unsafe {
                    if LoadLibraryExW(dll_wide.as_ptr(), std::ptr::null_mut(), 0x0000_0008).is_null() {
                        eprintln!("VieNeu failed to preload CUDA DLL: {}", full.display());
                    }
                }
            }
        }
    }
}

#[cfg(windows)]
unsafe extern "system" {
    fn SetDllDirectoryW(path: *const u16) -> i32;
    fn LoadLibraryExW(
        path: *const u16,
        file: *mut core::ffi::c_void,
        flags: u32,
    ) -> *mut core::ffi::c_void;
}

#[cfg(test)]
mod tests {
    use super::{VieneuEngine, STREAM_LEAD_IN_FRAMES, STREAM_REGULAR_CHUNK_FRAMES};

    #[test]
    fn near_eos_keeps_generating_until_model_predicts_end() {
        let mut logits = [0.0; 8];
        logits[1] = 5.0;
        let eos = super::EOS_SPEECH as usize;
        logits[eos] = 4.9;
        assert!(!super::predicts_speech_end(&logits));
        logits[eos] = 5.0;
        assert!(!super::predicts_speech_end(&logits));
        logits[eos] = 5.1;
        assert!(super::predicts_speech_end(&logits));
    }

    #[test]
    fn streaming_uses_short_lead_in_then_regular_chunks() {
        assert_eq!(VieneuEngine::stream_chunk_target(false), 6);
        assert_eq!(
            VieneuEngine::stream_chunk_target(false),
            STREAM_LEAD_IN_FRAMES
        );
        assert_eq!(
            VieneuEngine::stream_chunk_target(true),
            STREAM_REGULAR_CHUNK_FRAMES
        );
        assert!(STREAM_REGULAR_CHUNK_FRAMES > STREAM_LEAD_IN_FRAMES);
    }
}

fn wav_pcm_s16le(wav: &[u8]) -> Option<Vec<i16>> {
    if wav.len() < 12 || &wav[0..4] != b"RIFF" || &wav[8..12] != b"WAVE" {
        return None;
    }
    let mut offset = 12usize;
    while offset.checked_add(8)? <= wav.len() {
        let size = u32::from_le_bytes(wav[offset + 4..offset + 8].try_into().ok()?) as usize;
        let data_start = offset + 8;
        let data_end = data_start.checked_add(size)?;
        if data_end > wav.len() {
            return None;
        }
        if &wav[offset..offset + 4] == b"data" {
            return Some(
                wav[data_start..data_end]
                    .chunks_exact(2)
                    .map(|bytes| i16::from_le_bytes([bytes[0], bytes[1]]))
                    .collect(),
            );
        }
        offset = data_end + (size & 1);
    }
    None
}

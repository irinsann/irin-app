// The caller has already verified Access. Accept only the recorder's fixed
// 16 kHz mono PCM format, bounding both inference time and request memory.
const LIMIT = 44 + 32000 * 60;
function reply(status, body) {
  return Response.json(body, {status, headers: {'Cache-Control':'private, no-store'}});
}

export async function voice(request, ai) {
  const fail = (status, error) => reply(status, {error});
  if (request.method !== 'POST') return fail(405, '请使用 POST');
  if (request.headers.has('Origin') || request.headers.has('Sec-Fetch-Site')) return fail(403, '请求来源无效');
  if (request.headers.get('Content-Type') !== 'audio/wav') return fail(415, '录音格式不支持');
  if (!ai?.run) return fail(503, '语音服务尚未配置');
  const tooLarge = () => fail(413, '录音不能超过 60 秒');
  if (Number(request.headers.get('Content-Length')) > LIMIT) return tooLarge();
  if (!request.body) return fail(400, '没有录音');
  const reader = request.body.getReader();
  const data = new Uint8Array(LIMIT);
  let length = 0;
  try {
    while (true) {
      const {done, value} = await reader.read();
      if (done) break;
      if (length + value.length > LIMIT) {
        await reader.cancel();
        return tooLarge();
      }
      data.set(value, length);
      length += value.length;
    }
  } catch { return fail(400, '录音上传中断'); }
  const view = new DataView(data.buffer);
  const u16 = i => view.getUint16(i, true);
  const u32 = i => view.getUint32(i, true);
  const tag = i => String.fromCharCode(...data.subarray(i,i+4));
  if (length < 44+9600 || length%2 || tag(0)!=='RIFF' || u32(4)!==length-8 ||
      tag(8)!=='WAVE' || tag(12)!=='fmt ' || u32(16)!==16 || u16(20)!==1 || u16(22)!==1 ||
      u32(24)!==16000 || u32(28)!==32000 || u16(32)!==2 || u16(34)!==16 ||
      tag(36)!=='data' || u32(40)!==length-44) return fail(400, '录音过短或格式异常');
  let binary = '';
  for (let i=0; i<length; i+=8192) binary += String.fromCharCode(...data.subarray(i,Math.min(length,i+8192)));
  try {
    const result = await ai.run('@cf/openai/whisper-large-v3-turbo', {
      audio: btoa(binary), task:'transcribe', language:'zh', vad_filter:true,
      initial_prompt:'以下是简体中文口述，包含英文单词和数字。'
    });
    const text = result?.text?.trim();
    return text ? reply(200,{text}) : fail(422,'没有听清，请靠近麦克风重试');
  } catch { return fail(502,'语音识别暂时不可用，请稍后重试'); }
}

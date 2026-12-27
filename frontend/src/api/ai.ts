import request from './request'

export function aiChat(message: string, context?: string) {
  return request.post<any, { code: number; data: { reply: string } }>('/api/ai/chat', { message, context })
}

export async function aiChatStream(message: string, onChunk: (chunk: string) => void, context?: string) {
  const baseURL = import.meta.env.VITE_API_BASE_URL || ''
  const token = localStorage.getItem('token') || sessionStorage.getItem('token')

  const response = await fetch(`${baseURL}/api/ai/chat/stream`, {
    method: 'POST',
    headers: {
      'Content-Type': 'application/json',
      ...(token ? { Authorization: `Bearer ${token}` } : {}),
    },
    body: JSON.stringify({ message, context }),
  })

  if (!response.ok || !response.body) {
    throw new Error('AI 流式请求失败')
  }

  const reader = response.body.getReader()
  const decoder = new TextDecoder('utf-8')
  let buffer = ''

  while (true) {
    const { done, value } = await reader.read()
    if (done) break

    buffer += decoder.decode(value, { stream: true })
    const events = buffer.split(/\r?\n\r?\n/)
    buffer = events.pop() || ''

    for (const event of events) {
      const data = event
        .split(/\r?\n/)
        .filter((line) => line.startsWith('data:'))
        .map((line) => line.slice(5).trimStart())
        .join('\n')

      if (data && data !== '[DONE]') {
        onChunk(data)
      }
    }
  }

  const tail = buffer
    .split(/\r?\n/)
    .filter((line) => line.startsWith('data:'))
    .map((line) => line.slice(5).trimStart())
    .join('\n')

  if (tail && tail !== '[DONE]') {
    onChunk(tail)
  }
}
export function extractResourceKnowledge(resourceId: number) {
  return request.post<any, { code: number; data: { id: number; resultJson: string; status: string } }>(
    '/api/ai/knowledge-extract',
    { resourceId },
  )
}

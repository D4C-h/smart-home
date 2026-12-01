export async function requestApi(path, options = {}) {
  const response = await fetch(`/api${path}`, {
    ...options,
    credentials: 'same-origin',
  })

  if (!response.ok) {
    const error = new Error(`请求失败（HTTP ${response.status}）`)
    error.status = response.status
    throw error
  }

  return response
}

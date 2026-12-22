import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import userApi, { AvatarUploadError } from './user.api'

const { post } = vi.hoisted(() => ({ post: vi.fn() }))
vi.mock('../utils/http', () => ({ default: { post } }))

const upload = {
  uploadUrl: 'https://storage.example.test/avatar.png?X-Amz-Signature=test',
  headers: { 'Content-Type': 'image/png', 'x-amz-tagging': 'status=pending' },
  url: 'https://images.example.test/avatar.png'
}

describe('userApi.uploadAvatar', () => {
  const image = new File(['test'], 'avatar.png', { type: 'image/png' })
  const putFile = vi.fn<typeof fetch>()

  beforeEach(() => {
    post.mockReset().mockResolvedValue({ data: upload })
    putFile.mockReset().mockResolvedValue(new Response(null, { status: 200 }))
    vi.stubGlobal('fetch', putFile)
  })

  afterEach(() => vi.unstubAllGlobals())

  it('xin URL bằng metadata, PUT file với các header đã ký và trả về URL CloudFront', async () => {
    await expect(userApi.uploadAvatar(image)).resolves.toBe(upload.url)
    expect(post).toHaveBeenCalledWith('users/me/avatar/upload-url', { contentType: image.type, size: image.size })
    expect(putFile).toHaveBeenCalledWith(upload.uploadUrl, { method: 'PUT', headers: upload.headers, body: image })
  })

  it('giữ nguyên lỗi API khi xin URL thất bại', async () => {
    const validationError = new Error('Giá trị size không hợp lệ')
    post.mockRejectedValueOnce(validationError)

    await expect(userApi.uploadAvatar(image)).rejects.toBe(validationError)
    expect(putFile).not.toHaveBeenCalled()
  })

  it('báo lỗi khi S3 trả HTTP 403', async () => {
    putFile.mockResolvedValueOnce(new Response(null, { status: 403 }))

    await expect(userApi.uploadAvatar(image)).rejects.toBeInstanceOf(AvatarUploadError)
  })

  it('báo lỗi khi trình duyệt không gửi được file tới S3', async () => {
    putFile.mockRejectedValueOnce(new TypeError('Failed to fetch'))

    await expect(userApi.uploadAvatar(image)).rejects.toBeInstanceOf(AvatarUploadError)
  })
})

import { UpdateProfileBody, User } from '../types/user.type'
import http from '../utils/http'

const URL = 'users/me'

interface AvatarUploadResponse {
  uploadUrl: string
  headers: Record<string, string>
  url: string
}

export class AvatarUploadError extends Error {}

const userApi = {
  getMe() {
    return http.get<User>(URL)
  },

  updateMe(body: UpdateProfileBody) {
    return http.put<User>(URL, body)
  },

  async uploadAvatar(file: File): Promise<string> {
    const { data } = await http.post<AvatarUploadResponse>(`${URL}/avatar/upload-url`, {
      contentType: file.type,
      size: file.size
    })

    // S3 xác thực bằng chữ ký trong uploadUrl. Instance http của app gắn thêm JWT nên chỉ dùng cho BE.
    const response = await fetch(data.uploadUrl, { method: 'PUT', headers: data.headers, body: file }).catch(() => {
      throw new AvatarUploadError('Không thể kết nối kho ảnh, vui lòng thử lại')
    })
    if (!response.ok) {
      throw new AvatarUploadError('Không thể tải ảnh lên, vui lòng thử lại')
    }

    return data.url
  }
}

export default userApi

import { expect, test } from '@playwright/test'

const API = process.env.E2E_API_URL ?? 'http://localhost:8081/api'

interface Variant {
  id: string
  name: string
  price: number
  quantity: number
}

// Cùng định dạng với formatCurrency của FE: 459000 → "459.000"
const formatCurrency = (value: number) => new Intl.NumberFormat('de-DE').format(value)

// Luồng chính của người mua, đi qua mọi tầng: nginx phục vụ FE, FE gọi BE, BE ghi MySQL do Flyway dựng.
// Dùng tài khoản và sản phẩm của dữ liệu mẫu (profile demo).
test('đăng nhập → chọn phân loại → mua ngay → đặt hàng → thấy đơn trong Đơn mua', async ({ page, request }) => {
  // Tìm qua API một sản phẩm có nhiều phân loại, lấy phân loại ĐẮT NHẤT còn hàng của nó (dữ liệu mẫu có phân loại đã
  // hết). Đắt nhất để giá của nó khác product.price (giá thấp nhất): FE lỡ tính tiền theo product là test bắt được.
  // Danh sách không trả phân loại (API_SPEC §2.3) nên phải đọc chi tiết từng sản phẩm.
  const list = await (await request.get(`${API}/products?limit=100`)).json()
  let product: { id: string; name: string; variants: Variant[] } | undefined
  let variant: Variant | undefined
  for (const item of list.items) {
    const detail = await (await request.get(`${API}/products/${item.id}`)).json()
    variant = detail.variants
      .filter((v: Variant) => v.name !== '' && v.quantity > 0)
      .sort((a: Variant, b: Variant) => b.price - a.price)[0]
    if (variant && variant.price !== detail.price) {
      product = detail
      break
    }
  }
  if (!product || !variant)
    throw new Error('dữ liệu mẫu phải có sản phẩm nhiều phân loại khác giá, còn hàng (seed V2_1)')

  // "Mua ngay" thêm vào giỏ, mà phân loại đã có trong giỏ thì BE cộng dồn (API_SPEC §7.2): một lần chạy hỏng giữa chừng
  // (kể cả lần chạy đầu trên CI trước khi retry) để lại dòng giỏ, lần sau số lượng thành 2 và tổng tiền lệch.
  // Xoá đúng dòng của phân loại này, không đụng các dòng khác của giỏ mẫu.
  const login = await (
    await request.post(`${API}/auth/login`, { data: { email: 'an.nguyen@gmail.com', password: '123456' } })
  ).json()
  const headers = { Authorization: `Bearer ${login.accessToken}` }
  const cart = await (await request.get(`${API}/cart`, { headers })).json()
  const leftover = cart.find((item: { variant: Variant }) => item.variant.id === variant?.id)
  if (leftover) await request.delete(`${API}/cart/items/${leftover.id}`, { headers })

  await page.goto('/login')
  await page.locator('input[name="email"]').fill('an.nguyen@gmail.com')
  await page.locator('input[name="password"]').fill('123456')
  await page.locator('form button[type="submit"]').click()
  await expect(page).toHaveURL('/')
  await expect(page.getByText('an.nguyen@gmail.com')).toBeVisible()

  // Đường dẫn trang sản phẩm là "<tên>-i.<id>"; FE chỉ đọc phần id sau "-i.".
  await page.goto(`/san-pham-i.${product.id}`)
  // So không phân biệt hoa thường (tiêu đề hiện chữ hoa); escape vì tên có thể chứa ( ) + . là kí tự đặc biệt của regex.
  const escapedName = product.name.replace(/[.*+?^${}()|[\]\\]/g, '\\$&')
  await expect(page.getByRole('heading', { level: 1 })).toHaveText(new RegExp(escapedName, 'i'))
  const coverImage = page.getByRole('img', { name: product.name, exact: true }).first()
  await expect.poll(() => coverImage.evaluate((image: HTMLImageElement) => image.naturalWidth)).toBeGreaterThan(0)

  // Chưa chọn phân loại mà bấm mua thì bị nhắc, không sang trang đặt hàng.
  const buyNow = page.getByRole('button', { name: 'Mua ngay' })
  await buyNow.click()
  await expect(page.getByText('Vui lòng chọn phân loại hàng')).toBeVisible()
  // exact: tên phân loại có thể là phần đầu của tên khác ("iPhone 12" và "iPhone 12 Pro Max").
  await page.getByRole('button', { name: variant.name, exact: true }).click()
  await expect(page.getByText('Vui lòng chọn phân loại hàng')).toBeHidden()
  await buyNow.click()

  // Đợi thứ chỉ trang đặt hàng mới có, rồi mới kiểm URL và tên sản phẩm. Nếu FE gửi sai id dòng giỏ, trang đặt hàng
  // hiện thoáng qua rồi đẩy về giỏ: URL vẫn kịp khớp /checkout và giỏ cũng có tên sản phẩm, nên hai câu đó đứng
  // trước thì vẫn qua.
  const placeOrder = page.getByRole('button', { name: 'Đặt hàng' })
  await expect(placeOrder).toBeVisible()
  await expect(page).toHaveURL(/\/checkout$/)
  await expect(page.getByText(product.name)).toBeVisible()
  await expect(page.getByText(`Phân loại: ${variant.name}`)).toBeVisible()
  await expect(page.getByText('Tổng tiền hàng').locator('..')).toContainText(`₫${formatCurrency(variant.price)}`)
  // Trang đặt hàng điền sẵn tên, số điện thoại, địa chỉ từ hồ sơ của tài khoản mẫu.
  await expect(page.locator('input[name="recipientPhone"]')).not.toHaveValue('')
  await placeOrder.click()

  // Đặt xong thì sang trang chi tiết đơn vừa tạo, trạng thái chờ xác nhận.
  await expect(page).toHaveURL(/\/user\/purchase\/\d+/)
  await expect(page.getByText(product.name)).toBeVisible()
  await expect(page.getByText(`Phân loại: ${variant.name}`)).toBeVisible()
  await expect(page.getByText('Chờ xác nhận').first()).toBeVisible()

  // Đơn có trong danh sách Đơn mua.
  await page.goto('/user/purchase')
  await expect(page.getByText(product.name).first()).toBeVisible()
})

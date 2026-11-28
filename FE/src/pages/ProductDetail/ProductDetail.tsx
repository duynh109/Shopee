import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { useNavigate, useParams } from 'react-router-dom'
import DOMPurify from 'dompurify'
import classNames from 'classnames'
import { useContext, useEffect, useMemo, useRef, useState } from 'react'

import productApi from '../../apis/product.api'
import ProductRating from '../../components/ProductRating'
import {
  formatCurrency,
  formatNumberToSocialStyle,
  getIdFromNameId,
  hasDiscount,
  isAxiosUnprocessableEntityError,
  rateSale
} from '../../utils/utils'
import { ProblemDetail } from '../../types/utils.type'
import { Product as ProductType, ProductListConfig, Variant } from '../../types/product.type'
import Product from '../ProductList/components/Product'
import QuantityController from '../../components/QuantityController'
import cartApi from '../../apis/cart.api'
import path from '../../constants/path'
import { AppContext } from '../../contexts/app.context'
import { toast } from 'react-toastify'

// key={nameId}: bấm sang sản phẩm khác (mục "Có thể bạn cũng thích") thì route vẫn là một, chỉ đổi :nameId, nên React giữ
// nguyên component và state cũ (số lượng đã chọn, vị trí slider ảnh) bị mang sang sản phẩm mới — có thể vượt tồn kho
// của nó. Đổi key buộc React dựng lại component từ đầu, mọi state về giá trị ban đầu mà không cần useEffect reset tay
export default function ProductDetail() {
  const { nameId } = useParams()
  return <ProductDetailContent key={nameId} />
}

function ProductDetailContent() {
  const queryClient = useQueryClient()
  const navigate = useNavigate()
  const { isAuthenticated } = useContext(AppContext)
  const [buyCount, setBuyCount] = useState(1)
  // Chỉ giữ id phân loại đã chọn; giá, tồn kho, ảnh luôn đọc từ product (dữ liệu server) theo id này
  const [selectedVariantId, setSelectedVariantId] = useState<string | null>(null)
  const [showVariantError, setShowVariantError] = useState(false)
  const { nameId } = useParams()
  const id = getIdFromNameId(nameId as string)
  const { data: productDetailData } = useQuery({
    queryKey: ['product', id],
    queryFn: () => productApi.getProductDetail(id as string)
  })
  const [currentIndexImages, setCurrentIndexImages] = useState([0, 5])
  const [activeImage, setActiveImage] = useState('')
  const product = productDetailData?.data
  const variants = product?.variants ?? []
  // Sản phẩm chỉ có một phân loại (thường là phân loại mặc định tên "") thì chọn sẵn nó, người mua không phải bấm gì
  const variant = variants.length === 1 ? variants[0] : variants.find((v) => v.id === selectedVariantId)
  const imageRef = useRef<HTMLImageElement>(null)
  const currentImages = useMemo(
    () => (product ? product.images.slice(...currentIndexImages) : []),
    [product, currentIndexImages]
  )

  // `exclude` loại chính sản phẩm đang xem khỏi danh sách "sản phẩm tương tự" (API_SPEC §5.1)
  const queryConfig: ProductListConfig = {
    limit: '20',
    page: '1',
    category: product?.category.id,
    exclude: product?.id
  }
  const { data: productsData } = useQuery({
    queryKey: ['products', queryConfig],
    queryFn: () => {
      return productApi.getProducts(queryConfig)
    },
    enabled: Boolean(product),
    staleTime: 3 * 60 * 1000
  })

  const addToCartMutation = useMutation({
    mutationFn: (body: { variantId: string; quantity: number }) => cartApi.addToCart(body),
    onError: (error) => {
      // Interceptor không hiện toast cho 422, nên tự hiện. Vượt tồn kho: errors.quantity (API_SPEC §7.2)
      if (isAxiosUnprocessableEntityError<ProblemDetail>(error)) {
        toast.error(error.response?.data.errors?.quantity ?? error.response?.data.title)
      }
    }
  })

  useEffect(() => {
    if (product && product.images.length > 0) setActiveImage(product.images[0])
  }, [product])

  const next = () => {
    if (currentIndexImages[1] < (product as ProductType).images.length) {
      setCurrentIndexImages((prev) => [prev[0] + 1, prev[1] + 1])
    }
  }

  const prev = () => {
    if (currentIndexImages[0] > 0) {
      setCurrentIndexImages((prev) => [prev[0] - 1, prev[1] - 1])
    }
  }

  const chooseActive = (img: string) => {
    setActiveImage(img)
  }

  const handleZoom = (event: React.MouseEvent<HTMLDivElement, MouseEvent>) => {
    const rect = event.currentTarget.getBoundingClientRect()
    const image = imageRef.current as HTMLImageElement
    const { naturalWidth, naturalHeight } = image
    const { offsetX, offsetY } = event.nativeEvent
    const top = offsetY * (1 - naturalHeight / rect.height)
    const left = offsetX * (1 - naturalWidth / rect.width)
    image.style.width = naturalWidth + 'px'
    image.style.height = naturalHeight + 'px'
    image.style.maxWidth = 'unset'
    image.style.top = top + 'px'
    image.style.left = left + 'px'
  }

  const handleRemoveZoom = () => {
    imageRef.current?.removeAttribute('style')
  }

  const handleBuyCount = (value: number) => {
    setBuyCount(value)
  }

  const chooseVariant = (chosen: Variant) => {
    setSelectedVariantId(chosen.id)
    setShowVariantError(false)
    // Đang chọn 5 cái mà phân loại mới chỉ còn 3 thì hạ xuống 3, không để BE trả 422 lúc bấm mua
    setBuyCount((count) => Math.min(count, chosen.quantity))
    if (chosen.image) setActiveImage(chosen.image)
  }

  // Chưa chọn phân loại thì hiện lời nhắc ngay dưới ô chọn thay vì gọi API (BE sẽ trả 422 "Vui lòng chọn phân loại hàng")
  const requireVariant = () => {
    if (!variant) setShowVariantError(true)
    return variant
  }

  // Trang sản phẩm là công khai nên người chưa đăng nhập vẫn thấy hai nút mua. Chặn ở đây thay vì gọi API: BE sẽ trả
  // 401 và interceptor hiểu đó là "phiên hết hạn" (hiện toast sai, vì họ chưa từng có phiên). Trả về true nếu đã chặn.
  const redirectToLoginIfNeeded = () => {
    if (isAuthenticated) return false
    toast.info('Vui lòng đăng nhập để mua hàng')
    navigate(path.login)
    return true
  }

  const addToCart = () => {
    const chosen = requireVariant()
    if (!chosen || redirectToLoginIfNeeded()) return
    addToCartMutation.mutate(
      { variantId: chosen.id, quantity: buyCount },
      {
        onSuccess: () => {
          toast.success('Đã thêm sản phẩm vào giỏ hàng', { autoClose: 1000 })
          queryClient.invalidateQueries({ queryKey: ['cart'] })
        }
      }
    )
  }

  // Mua ngay = thêm vào giỏ rồi sang thẳng trang đặt hàng chỉ với dòng giỏ vừa thêm.
  // Lưu ý: phân loại đã có trong giỏ thì BE cộng dồn vào dòng cũ, nên đơn lấy theo số lượng SAU khi cộng.
  const buyNow = () => {
    const chosen = requireVariant()
    if (!chosen || redirectToLoginIfNeeded()) return
    addToCartMutation.mutate(
      { variantId: chosen.id, quantity: buyCount },
      {
        onSuccess: async (response) => {
          // Chờ giỏ tải lại xong rồi mới chuyển trang, để trang đặt hàng đã có sẵn dòng vừa thêm trong cache
          await queryClient.invalidateQueries({ queryKey: ['cart'] })
          navigate(path.checkout, { state: { cartItemIds: [response.data.id] } })
        }
      }
    )
  }

  if (!product) return null
  const showVariantPicker = variants.some((v) => v.name !== '')
  // Chưa chọn phân loại thì tồn kho là tổng mọi phân loại, giá là khoảng thấp nhất – cao nhất (nếu các phân loại khác giá)
  const stock = variant ? variant.quantity : variants.reduce((sum, v) => sum + v.quantity, 0)
  // Hết hàng thì khoá ô số lượng và hai nút mua. Không khoá thì bấm vào BE vẫn từ chối (422, "vượt quá số lượng trong kho")
  const isOutOfStock = stock <= 0
  const maxPrice = Math.max(...variants.map((v) => v.price))
  const isPriceRange = !variant && maxPrice !== product.price
  // Variant và product cùng có price, priceBeforeDiscount: chưa chọn thì hiện giá của phân loại rẻ nhất (product.price)
  const shownPrice = variant ?? product
  return (
    <div className='bg-gray-100 py-6'>
      <div className='container'>
        <div className='rounded-sm bg-white p-4 shadow-sm'>
          <div className='grid grid-cols-12 gap-9'>
            <div className='col-span-5'>
              <div
                className='relative w-full cursor-zoom-in overflow-hidden pt-[100%] shadow'
                onMouseMove={handleZoom}
                onMouseLeave={handleRemoveZoom}
              >
                <img
                  src={activeImage}
                  alt={product.name}
                  className='pointer-events-none absolute left-0 top-0 h-full w-full object-cover'
                  ref={imageRef}
                />
              </div>
              <div className='relative mt-4 grid grid-cols-5 gap-2'>
                <button
                  className='absolute left-0 top-1/2 z-10 h-9 w-5 -translate-y-1/2 bg-black/20 text-white'
                  onClick={prev}
                >
                  <svg
                    xmlns='http://www.w3.org/2000/svg'
                    fill='none'
                    viewBox='0 0 24 24'
                    strokeWidth={1.5}
                    stroke='currentColor'
                    className='size-5'
                  >
                    <path strokeLinecap='round' strokeLinejoin='round' d='M15.75 19.5 8.25 12l7.5-7.5' />
                  </svg>
                </button>
                {currentImages.map((img) => {
                  const isActive = img === activeImage
                  return (
                    <div
                      className='relative w-full cursor-pointer pt-[100%]'
                      key={img}
                      onMouseEnter={() => chooseActive(img)}
                    >
                      <img
                        src={img}
                        alt={product.name}
                        className='absolute left-0 top-0 h-full w-full cursor-pointer object-cover'
                      />
                      {isActive && <div className='absolute inset-0 border-2 border-orange' />}
                    </div>
                  )
                })}
                <button
                  className='absolute right-0 top-1/2 z-10 h-9 w-5 -translate-y-1/2 bg-black/20 text-white'
                  onClick={next}
                >
                  <svg
                    xmlns='http://www.w3.org/2000/svg'
                    fill='none'
                    viewBox='0 0 24 24'
                    strokeWidth={1.5}
                    stroke='currentColor'
                    className='size-5'
                  >
                    <path strokeLinecap='round' strokeLinejoin='round' d='m8.25 4.5 7.5 7.5-7.5 7.5' />
                  </svg>
                </button>
              </div>
            </div>
            <div className='col-span-7'>
              <h1 className='text-xl font-medium uppercase'>{product.name}</h1>
              <div className='mt-3 flex items-center'>
                <div className='flex items-center'>
                  <span className='mr-1 border-b border-black'>{product.rating}</span>
                  <ProductRating rating={product.rating} />
                </div>
                <div className='mx-4 h-6 w-[1px] bg-gray-300'></div>
                <div className='flex items-center'>
                  <span className='mr-1 border-b border-black'>2,5k</span>
                  <span className='text-gray-500'>Đánh giá</span>
                </div>
                <div className='mx-4 h-6 w-[0.5px] bg-gray-300'></div>
                <div className='flex items-center'>
                  <span className='mr-1'>{formatNumberToSocialStyle(product.sold)}</span>
                  <span className='text-gray-500'>Đã bán</span>
                </div>
              </div>
              <div className='mt-8 flex items-center bg-gray-50 px-5 py-4'>
                <div className='text-3xl font-medium text-orange'>
                  {isPriceRange
                    ? `₫${formatCurrency(product.price)} - ₫${formatCurrency(maxPrice)}`
                    : `₫${formatCurrency(shownPrice.price)}`}
                </div>
                {!isPriceRange && hasDiscount(shownPrice.priceBeforeDiscount, shownPrice.price) && (
                  <>
                    <div className='ml-3 text-gray-500 line-through'>
                      ₫{formatCurrency(shownPrice.priceBeforeDiscount)}
                    </div>
                    <div className='ml-3 bg-orange/10 px-1 text-xs font-bold text-orange'>
                      -{rateSale(shownPrice.priceBeforeDiscount, shownPrice.price)}%
                    </div>
                  </>
                )}
              </div>
              {showVariantPicker && (
                <div className={classNames('mt-8 p-2', { 'bg-red-50': showVariantError })}>
                  <div className='flex items-baseline'>
                    <div className='w-24 flex-shrink-0 text-gray-500'>Phân Loại</div>
                    <div className='flex flex-wrap gap-2'>
                      {variants.map((v) => {
                        const isSelected = v.id === variant?.id
                        return (
                          // Hết hàng thì disabled: làm mờ và không bấm được, thay vì để người mua chọn rồi mới báo lỗi
                          <button
                            key={v.id}
                            type='button'
                            aria-pressed={isSelected}
                            disabled={v.quantity <= 0}
                            onClick={() => chooseVariant(v)}
                            className={classNames(
                              'min-w-20 rounded-sm border bg-white px-4 py-2 text-sm disabled:cursor-not-allowed disabled:bg-gray-50 disabled:text-gray-300',
                              isSelected
                                ? 'border-orange text-orange'
                                : 'border-gray-300 enabled:hover:border-orange enabled:hover:text-orange'
                            )}
                          >
                            {v.name}
                          </button>
                        )
                      })}
                    </div>
                  </div>
                  {showVariantError && <div className='mt-3 text-sm text-red-500'>Vui lòng chọn phân loại hàng</div>}
                </div>
              )}
              <div className='mt-8 flex items-center px-2'>
                <div className='w-24 flex-shrink-0 text-gray-500'>Số Lượng</div>
                <QuantityController
                  onDecrease={handleBuyCount}
                  onIncrease={handleBuyCount}
                  onType={handleBuyCount}
                  value={buyCount}
                  max={stock}
                  classNameWrapper={isOutOfStock ? 'pointer-events-none opacity-60' : ''}
                />
                {isOutOfStock ? (
                  <div className='ml-4 text-sm font-medium text-red-500'>Hết hàng</div>
                ) : (
                  <div className='ml-4 text-sm text-gray-500'>{stock} sản phẩm có sẵn</div>
                )}
              </div>
              <div className='mt-8 flex items-center px-2'>
                <button
                  onClick={addToCart}
                  disabled={addToCartMutation.isPending || isOutOfStock}
                  className='flex h-12 items-center justify-center rounded-sm border border-orange bg-orange/10 px-5 capitalize text-orange shadow-sm hover:bg-orange/5 disabled:cursor-not-allowed disabled:opacity-60'
                >
                  <img
                    alt='icon-add-to-cart'
                    className='mr-[10px] size-5'
                    src='https://deo.shopeemobile.com/shopee/shopee-pcmall-live-sg/productdetailspage/0f3bf6e431b6694a9aac.svg'
                  ></img>
                  Thêm vào giỏ hàng
                </button>
                <button
                  onClick={buyNow}
                  disabled={addToCartMutation.isPending || isOutOfStock}
                  className='ml-4 flex h-12 min-w-[5rem] items-center justify-center rounded-sm bg-orange px-10 capitalize text-white shadow-sm outline-none hover:bg-orange/90 disabled:cursor-not-allowed disabled:opacity-60'
                >
                  Mua ngay
                </button>
              </div>
            </div>
          </div>
        </div>
        <div className='mt-4 rounded-sm bg-white p-5 shadow-sm'>
          <div className='rounded bg-gray-50 p-4 text-lg uppercase text-slate-700'>Mô tả sản phẩm</div>
          <div className='mx-4 mb-4 mt-6 text-sm leading-loose'>
            <div
              dangerouslySetInnerHTML={{
                __html: DOMPurify.sanitize(product.description)
              }}
            />
          </div>
        </div>
        <div className='mt-6'>
          <div className='uppercase text-gray-400'>CÓ THỂ BẠN CŨNG THÍCH</div>
          {productsData && (
            <div className='mt-3 grid grid-cols-2 gap-3 md:grid-cols-4 lg:grid-cols-5 xl:grid-cols-6'>
              {productsData.data.items.map((product) => (
                <div className='col-span-1' key={product.id}>
                  <Product product={product} />
                </div>
              ))}
            </div>
          )}
        </div>
      </div>
    </div>
  )
}

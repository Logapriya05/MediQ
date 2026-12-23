import { Link } from 'react-router-dom'
import { assets } from '../assets'
import PageTitle from '../components/PageTitle'

export default function Contact() {
  return (
    <div>
      <PageTitle title='Contact us' className='text-center text-2xl pt-10 text-[#707070]'>CONTACT <span className='text-gray-700 font-semibold'>US</span></PageTitle>
      <div className='my-10 flex flex-col justify-center md:flex-row gap-10 mb-28 text-sm'>
        <img className='w-full md:max-w-[360px]' src={assets.contact_image} alt='' />
        <div className='flex flex-col justify-center items-start gap-6'>
          <h2 className='font-semibold text-lg text-gray-600'>OUR OFFICE</h2>
          <p className='text-gray-500'>Demo address<br />Chennai, India</p>
          <p className='text-gray-500'>Tel: +91 00000 00000<br />Email: support@mediq.example</p>
          <h2 className='font-semibold text-lg text-gray-600'>DOCTORS</h2>
          <p className='text-gray-500'>Practising doctor? Join MediQ and manage your schedule online.</p>
          <Link to='/doctor/register' className='border border-black px-8 py-4 text-sm hover:bg-primary hover:border-primary hover:text-white transition-all duration-500'>Register as a doctor</Link>
        </div>
      </div>
    </div>
  )
}
